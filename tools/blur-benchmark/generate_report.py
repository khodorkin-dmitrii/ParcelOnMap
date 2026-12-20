"""Compact report for sharing; never treats SMOKE as comparative evidence."""
import json
from collections import Counter


def fmt(value):
    return 'unavailable' if value is None else f'{value:.3f}' if isinstance(value, float) else str(value)


def generate(root, result):
    run, scenarios = result['run'], result['scenarios']
    lines = ['# Blur benchmark report — '+run['kind'], '', '## 1. Run information', '',
             '```json', json.dumps(run, indent=2, ensure_ascii=False), '```', '',
             'Device: [device-info.json](device-info.json). Compilation: Full; R8=false; theme=Dark, dynamicColor=false.', '',
             '## 2. Execution summary', '', str(dict(Counter(i['status'] for i in result['iterations']))), '',
             '## 3. Frame timing summary', '',
             'Values: median of per-iteration percentiles, ms. Counts are CPU application-frame samples, not Maps FPS.', '',
             '| Scenario | Frames | CPU P50 | CPU P95 | CPU P99 | Overrun P95 | Overrun P99 | GPU P95 | Presented FPS | Jank % |',
             '|---|---:|---:|---:|---:|---:|---:|---|---|---|']
    for key, s in scenarios.items():
        vals = [key, s['frameCount']]+[s['metrics'][m][p]['median'] for m,p in [('frameDurationCpuMs','p50'),('frameDurationCpuMs','p95'),('frameDurationCpuMs','p99'),('frameOverrunMs','p95'),('frameOverrunMs','p99')]]+[None]*3
        lines.append('| '+' | '.join(map(fmt, vals))+' |')
    lines += ['', '## 4. Snapshot pipeline', '',
              '| Scenario/iteration | Requested rate | Callback Hz | Published Hz | Callback P50/P95 ms | Scale P95 ms | Request-to-draw P95 ms | Failures |',
              '|---|---:|---:|---:|---|---:|---:|---:|']
    for r in result['iterations']:
        s = r.get('snapshot', {}); c = r.get('config', {})
        requested_rate = c.get('snapshotHz') if c.get('acquisition') == 'MapSnapshot' else None
        lines.append('| '+' | '.join(map(fmt,[f"{r['scenarioId']}/{r['iteration']}", requested_rate,s.get('callbackRateHz'),s.get('publishedRateHz'),
                     f"{fmt(s.get('callbackLatencyMs',{}).get('median'))}/{fmt(s.get('callbackLatencyMs',{}).get('p95'))}",
                     s.get('scaleDurationMs',{}).get('p95'),s.get('requestToFirstDrawMs',{}).get('p95'),s.get('failures')]))+' |')
    lines += ['', '## 5. Baseline comparisons', '',
              'Observed incremental overhead; percentile differences are not GPU command durations. No significance claims from three iterations.', '']
    for pair in result['comparisons']:
        lines += [f"- {pair['scenario']} vs {pair['baseline']}: "+( '; '.join(pair['warnings']) if pair['warnings'] else json.dumps(pair['metrics']))]
    lines += ['', '## 6. Per-iteration results', '',
              'See [benchmark-iterations.csv](benchmark-iterations.csv); median/min/max in [benchmark-summary.csv](benchmark-summary.csv). Outliers are retained.', '']
    for r in result['iterations']:
        lines.append(f"- {r['scenarioId']}/{r['iteration']}: {r['status']}; "+'; '.join(r['warnings']+r.get('qualityWarnings',[])))
    lines += ['', '## 7. Data quality and limitations', '',
              '- SMOKE is an infrastructure check only; never use its values to rank algorithms.' if run['kind']=='SMOKE' else '- Conditions and effective configurations must be checked before interpretation.',
              '- FrameTimingMetric includes a few start/stop control frames. BlurLab.measurement marks the motion interval in the app trace.',
              '- Macrobenchmark CPU timings are not GPU duration or end-to-end latency. Negative overrun is deadline headroom.',
              '- Percentage of positive overruns is not all jank classifications.',
              '- Presented FPS, GPU duration/completion/utilization/memory are unavailable without a validated source. No reciprocal CPU-duration FPS.',
              '- Maps FrameTimeline surface coverage can be incomplete; Compose frames are not Maps renderer FPS. onMapLoaded is not a guarantee for every tile along the path.',
              '- Snapshot callbacks after window end and unfinished requests are boundary samples, excluded from in-window latencies and retained in raw data.',
              '- Battery temperature is not CPU/GPU temperature; thermal/display observations are in per-work device metadata. No global settings changes.',
              '- Full compilation repeats per work unit; order is seeded round-robin. Compilation and cooldown are outside measurement.',
              '- Optional Perfetto analysis: see trace-analysis.json and raw query outputs. Missing tools never create invented metrics.', '',
              '## 8. Artifact references', '',
              '- [Structured results](benchmark-results.json)', '- [Progress](progress.json)', '- [Snapshot CSV](snapshot-summary.csv)',
              '- raw/: unchanged Macrobenchmark JSON, session data and traces; logs/: host and instrumentation output.',
              '- [Trace analysis](trace-analysis.json), when requested and Trace Processor available.', '']
    (root/'benchmark-report.md').write_text('\n'.join(lines), encoding='utf-8')
