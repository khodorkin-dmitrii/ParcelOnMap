"""Standard-library analysis. Synthetic fixtures live only in tests/; raw JSON is immutable."""
import csv
import json
import math
import statistics
from pathlib import Path

PAIRS = [('A4', 'A2'), ('A11', 'A4'), ('A8', 'A11'), ('B3', 'B2'), ('B5', 'B3'),
         ('B7', 'B5'), ('C3', 'C2'), ('C5', 'C3'), ('C7', 'C5'), ('C7', 'C2')]
PERCENTILES = (50, 90, 95, 99)


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8-sig'))


def write(path, value):
    path = Path(path)
    temp = path.with_suffix(path.suffix + '.tmp')
    temp.write_text(json.dumps(value, indent=2, ensure_ascii=False, allow_nan=False), encoding='utf-8')
    temp.replace(path)


def percentile(values, p):
    """Linear interpolation, position (n-1)*p/100; preserves zero and negative values."""
    values = sorted(v for v in values if isinstance(v, (int, float)) and math.isfinite(v))
    if not values:
        return None
    x = (len(values)-1)*p/100
    lo, hi = math.floor(x), math.ceil(x)
    return values[lo] + (values[hi]-values[lo])*(x-lo)


def distribution(values):
    values = [v for v in values if v is not None]
    return {'count': len(values), 'median': percentile(values, 50), 'p95': percentile(values, 95),
            'maximum': max(values) if values else None}


def parse_macro(raw):
    """Macrobenchmark sampledMetrics.runs is an array of per-iteration frame arrays."""
    benchmarks = raw.get('benchmarks', [])
    if len(benchmarks) != 1:
        raise ValueError('Expected exactly one Macrobenchmark result per work unit')
    benchmark = benchmarks[0]
    sampled = benchmark.get('sampledMetrics', {})
    out = {}
    for key in ('frameDurationCpuMs', 'frameOverrunMs'):
        runs = sampled.get(key, {}).get('runs', [])
        if len(runs) != 1 or not isinstance(runs[0], list):
            out[key] = {'frames': [], **{f'p{p}': None for p in PERCENTILES}}
        else:
            frames = runs[0]
            if any(not isinstance(v, (int, float)) or not math.isfinite(v) for v in frames):
                raise ValueError(f'Invalid numeric samples in {key}')
            if key == 'frameDurationCpuMs' and any(v < 0 for v in frames):
                raise ValueError('Negative CPU duration samples')
            out[key] = {'frames': frames, **{f'p{p}': percentile(frames, p) for p in PERCENTILES}}
    cpu, overrun = out['frameDurationCpuMs']['frames'], out['frameOverrunMs']['frames']
    out.update(frameCount=len(cpu) or None,
               deadlineOverrunPercent=100*sum(v > 0 for v in overrun)/len(overrun) if overrun else None,
               maximumOverrunMs=max(overrun) if overrun else None,
               presentedFps=None, gpuDurationP95Ms=None, jankPercent=None)
    return out


def snapshot_metrics(data):
    start, end = data.get('startedNs', 0), data.get('endedNs', 0)
    duration = (end-start)/1e9 if end > start > 0 else None
    rows = data.get('samples', [])
    seen = set()
    accepted, invalid = [], []
    for row in rows:
        request = row.get('requestNs', 0)
        if row.get('id') in seen or not start <= request < end:
            invalid.append(row); continue
        seen.add(row.get('id'))
        # Zero means unavailable endpoint; never manufacture a zero latency.
        endpoints = [row.get(k, 0) for k in ('callbackNs', 'publishedNs', 'firstDrawNs')]
        if any(v and v < request for v in endpoints):
            invalid.append(row); continue
        a, b = row.get('scaleStartNs', 0), row.get('scaleEndNs', 0)
        if a and b and b < a:
            invalid.append(row); continue
        chain = [request]+[row.get(k,0) for k in ('callbackNs','scaleStartNs','scaleEndNs','publishedNs','firstDrawNs') if row.get(k,0)]
        if chain != sorted(chain):
            invalid.append(row); continue
        accepted.append(row)
    def latency(a, b):
        return distribution([(r[b]-r[a])/1e6 for r in accepted if r.get(a, 0) > 0 and r.get(b, 0) >= r[a]
                             and r[b] <= end])
    callbacks = sum(0 < r.get('callbackNs', 0) <= end for r in accepted)
    publications = sum(0 < r.get('publishedNs', 0) <= end for r in accepted)
    return {'durationSeconds': duration, 'requested': len(rows), 'callbacks': callbacks,
            'successes': sum(r.get('success', False) and 0 < r.get('callbackNs', 0) <= end for r in accepted),
            'failures': sum(not r.get('success', False) and 0 < r.get('callbackNs', 0) <= end for r in accepted),
            'published': publications, 'callbackRateHz': callbacks/duration if duration else None,
            'publishedRateHz': publications/duration if duration else None,
            'callbackLatencyMs': latency('requestNs', 'callbackNs'),
            'scaleDurationMs': latency('scaleStartNs', 'scaleEndNs'),
            'publicationLatencyMs': latency('callbackNs', 'publishedNs'),
            'requestToFirstDrawMs': latency('requestNs', 'firstDrawNs'),
            'requestCpuDurationMs': distribution([r['requestCpuNs']/1e6 for r in accepted if r.get('requestCpuNs',0)>0]),
            'boundaryIncomplete': sum(not r.get('callbackNs') or r['callbackNs'] > end for r in accepted),
            'invalidSamples': len(invalid), 'overflow': data.get('overflow', 0)}


def aggregate(items):
    """Median of like-named per-iteration percentiles, never pooled frame percentiles."""
    out = {}
    for metric in ('frameDurationCpuMs', 'frameOverrunMs'):
        out[metric] = {}
        for p in PERCENTILES:
            vals = [r['metrics'][metric][f'p{p}'] for r in items if r['metrics'][metric][f'p{p}'] is not None]
            out[metric][f'p{p}'] = {'median': statistics.median(vals) if vals else None,
                                   'min': min(vals) if vals else None, 'max': max(vals) if vals else None}
    return out


def compare(value, baseline, allow_relative=True):
    if value is None or baseline is None:
        return {'difference': None, 'relativePercent': None}
    return {'difference': value-baseline,
            'relativePercent': 100*(value-baseline)/baseline if allow_relative and baseline > 0 and value >= 0 else None}


def compatible_configs(a, b, allowed=()):
    ignored = {'scenarioId', 'config', 'requestedPreset', 'ready', 'issue'} | set(allowed)
    return [k for k in a.keys() | b.keys() if k not in ignored and a.get(k) != b.get(k)]


def comparison_differences(a, b, aa, bb):
    intentional = {
        ('A4','A2'): ['algorithm'], ('A11','A4'): ['algorithm','startDp','endDp'],
        ('A8','A11'): ['startDp','endDp'],
        ('B3','B2'): ['acquisition','appearance','effectSurface'],
        ('B5','B3'): ['algorithm'], ('B7','B5'): ['downsampling','effectSurface'],
        ('C3','C2'): ['acquisition','snapshotStage','snapshotDownsampling','bitmapInput'],
        ('C5','C3'): ['appearance','snapshotStage','snapshotDownsampling','bitmapProcessed','effectSurface'],
        ('C7','C5'): ['algorithm'],
        ('C7','C2'): ['algorithm','appearance','acquisition','bitmapInput','bitmapProcessed','effectSurface']}
    return compatible_configs(aa,bb,intentional[(a,b)])


def analyze(run_dir):
    root = Path(run_dir); progress = read(root/'progress.json'); config = read(root/'run-config.json')
    iterations = []
    for work in progress['work']:
        item = {**work, 'schemaVersion': 1, 'metrics': None, 'warnings': []}
        if work['status'] in ('COMPLETED', 'INVALID'):
            folder = root/work['artifacts']
            try:
                files = list(folder.rglob('*benchmarkData.json'))
                if len(files) != 1:
                    raise ValueError(f'Expected one raw JSON, got {len(files)}')
                item['metrics'] = parse_macro(read(files[0]))
                session = read(folder/'session.json')
                item['config'] = session['effectiveConfig']
                item['snapshot'] = snapshot_metrics(session['snapshot'])
                item['durationMs'] = (session['snapshot']['endedNs']-session['snapshot']['startedNs'])/1e6
                if not item['metrics']['frameCount']:
                    item['warnings'].append('Missing mandatory CPU frame samples')
                if not item['metrics']['frameOverrunMs']['frames']:
                    item['warnings'].append('Missing mandatory frame overrun samples')
                if not item['config']['ready'] or item['config']['issue']:
                    item['warnings'].append('Experimental source not ready / reported issue')
                if item['snapshot']['overflow'] or item['snapshot']['invalidSamples']:
                    item['warnings'].append('Invalid or overflowing snapshot samples')
                if item['snapshot']['failures']:
                    item['warnings'].append('Snapshot failures')
                if work['scenarioId'].startswith('C') and work['scenarioId'] != 'C2' and not item['snapshot']['successes']:
                    item['warnings'].append('No successful measured snapshot callbacks')
                if not item['config']['hardwareAcceleration']:
                    item['warnings'].append('Hardware acceleration unavailable')
                if item['durationMs'] < config['durationSeconds']*900:
                    item['warnings'].append('Measurement window shorter than requested')
                if (folder/'prepared.json').exists():
                    prepared = read(folder/'prepared.json')['effectiveConfig']
                    if compatible_configs(prepared, item['config'], ['effectSurface','bitmapInput','bitmapProcessed']):
                        item['warnings'].append('Prepared/effective configuration changed')
                    item['requestedConfig'] = prepared
                item['qualityWarnings'] = []
                if (folder/'device-before.json').exists() and (folder/'device-after.json').exists():
                    before, after = read(folder/'device-before.json'),read(folder/'device-after.json')
                    if (after.get('thermalStatus') or 0) >= 3:
                        item['warnings'].append('Thermal status >= SEVERE after measurement')
                    if before.get('thermalStatus') is None or after.get('thermalStatus') is None:
                        item['qualityWarnings'].append('Thermal status unavailable')
                    for key in ('resolution','density','rotation'):
                        if before.get(key) != after.get(key): item['warnings'].append('Device '+key+' changed')
                    if before.get('observedRefreshRate') != after.get('observedRefreshRate'):
                        item['qualityWarnings'].append('Observed refresh-rate metadata changed')
                if (root/'trace-analysis.json').exists():
                    traces = read(root/'trace-analysis.json').get('traces',[])
                    for trace in traces:
                        if trace.get('scenarioId') != work['scenarioId'] or trace.get('iteration') != work['iteration']: continue
                        for stat in trace.get('traceHealth',[]):
                            if stat['severity']=='data_loss': item['warnings'].append('Perfetto data loss: '+stat['name'])
                            else: item['qualityWarnings'].append('Perfetto stat error: '+stat['name']+' (inspect source coverage)')
                if item['warnings']:
                    item['status'] = 'INVALID'
                item['provenance'] = {'frameTiming': str(files[0].relative_to(root)),
                                      'snapshot': str((folder/'session.json').relative_to(root)),
                                      'aggregation': 'linear per-iteration percentiles; median of like percentiles across iterations',
                                      'extended': 'trace-analysis.json; unavailable metrics remain null'}
            except (ValueError, KeyError, OSError, TypeError) as error:
                item['status'] = 'INVALID'; item['warnings'].append(str(error))
        iterations.append(item)
    summaries = {}
    for scenario in config['scenarios']:
        items = [r for r in iterations if r['scenarioId'] == scenario]
        valid = [r for r in items if r['status'] == 'COMPLETED' and r['metrics']]
        geometries = {json.dumps({k: r['config'].get(k) for k in ('viewport','panels','origin','density')}, sort_keys=True) for r in valid}
        summaries[scenario] = {'requested': len(items), 'completed': sum(r['status'] in ('COMPLETED','INVALID') for r in items),
                               'valid': len(valid), 'invalid': sum(r['status'] == 'INVALID' for r in items),
                               'failed': sum(r['status'] == 'FAILED' for r in items),
                               'geometryMismatch': len(geometries) > 1, 'metrics': aggregate(valid),
                               'config': valid[0]['config'] if valid else None,
                               'frameCount': sum(r['metrics']['frameCount'] or 0 for r in valid) or None}
    comparisons = []
    for a, b in PAIRS:
        aa, bb = summaries.get(a), summaries.get(b)
        warning = []
        if config['kind'] == 'SMOKE': warning.append('SMOKE: performance comparisons disabled')
        if not aa or not bb or not aa['valid'] or not bb['valid']: warning.append('Missing valid pair')
        elif comparison_differences(a,b,aa['config'],bb['config']) or aa['geometryMismatch'] or bb['geometryMismatch']:
            warning.append('Incompatible effective geometry/configuration')
        values = {}
        if not warning:
            for m in ('frameDurationCpuMs','frameOverrunMs'):
                for p in PERCENTILES:
                    values[f'{m}.p{p}'] = compare(aa['metrics'][m][f'p{p}']['median'], bb['metrics'][m][f'p{p}']['median'])
        comparisons.append({'scenario': a, 'baseline': b, 'description': 'observed incremental overhead',
                            'metrics': values, 'jankPercentagePoints': None, 'fpsDifference': None, 'warnings': warning})
    result = {'schemaVersion': 1, 'run': config, 'iterations': iterations, 'scenarios': summaries, 'comparisons': comparisons}
    write(root/'benchmark-results.json', result)
    # Reflect invalidity to checkpoints. Successful valid work is never rerun by Resume.
    for w, item in zip(progress['work'], iterations):
        if item['status'] == 'INVALID': w['status'] = 'INVALID'; w['warnings'] = item['warnings']
    write(root/'progress.json', progress)
    export_csv(root, result)
    from generate_report import generate
    generate(root, result)
    return result


def export_csv(root, data):
    def table(name, fields, rows):
        with (root/name).open('w', newline='', encoding='utf-8-sig') as stream:
            writer = csv.DictWriter(stream, fieldnames=fields); writer.writeheader(); writer.writerows(rows)
    rows = []
    for r in data['iterations']:
        row = {'scenario': r['scenarioId'], 'iteration': r['iteration'], 'status': r['status']}
        for m in ('frameDurationCpuMs','frameOverrunMs'):
            for p in PERCENTILES: row[f'{m}.p{p}'] = (r['metrics'] or {}).get(m, {}).get(f'p{p}')
        rows.append(row)
    table('benchmark-iterations.csv', ['scenario','iteration','status']+[f'{m}.p{p}' for m in ('frameDurationCpuMs','frameOverrunMs') for p in PERCENTILES], rows)
    rows = []
    for scenario, s in data['scenarios'].items():
        row = {'scenario': scenario, **{k:s[k] for k in ('requested','completed','valid','invalid','failed','frameCount')}}
        for m in ('frameDurationCpuMs','frameOverrunMs'):
            for p in PERCENTILES:
                for stat in ('median','min','max'): row[f'{m}.p{p}.{stat}'] = s['metrics'][m][f'p{p}'][stat]
        rows.append(row)
    table('benchmark-summary.csv', list(rows[0]) if rows else ['scenario'], rows)
    rows = []
    for r in data['iterations']:
        s = r.get('snapshot', {})
        rows.append({'scenario':r['scenarioId'], 'iteration':r['iteration'], 'status':r['status'],
                     **{k:s.get(k) for k in ('requested','callbacks','successes','failures','callbackRateHz','publishedRateHz','boundaryIncomplete')},
                     **{f'{k}.p95':s.get(k,{}).get('p95') for k in ('callbackLatencyMs','scaleDurationMs','publicationLatencyMs','requestToFirstDrawMs')}})
    table('snapshot-summary.csv', list(rows[0]) if rows else ['scenario'], rows)
