"""Optional Perfetto inventory/steady-state queries; no inferred presentation or GPU timings."""
import csv
import io
import json
import shutil
import subprocess
import sys
import os
import time
import hashlib
from pathlib import Path
from analyze_results import read, write


def analyze(run_dir, processor=None):
    root = Path(run_dir)
    processor = processor or shutil.which('trace_processor') or shutil.which('trace_processor_shell')
    if not processor:
        write(root/'trace-analysis.json', {'status':'UNAVAILABLE','reason':'Trace Processor not installed or not specified',
                                          'presentedFps':None,'gpuDurationP95Ms':None})
        return
    executable = [sys.executable, processor] if Path(processor).suffix != '.exe' and not Path(processor).suffix else [processor]
    if str(processor).endswith('.py'): executable = [sys.executable, processor]
    artifacts = root/'trace-analysis'; artifacts.mkdir(exist_ok=True)
    results = []
    for work in read(root/'progress.json')['work']:
        if 'artifacts' not in work: continue
        for trace in (root/work['artifacts']).rglob('*.perfetto-trace'):
            entry = {'trace':str(trace.relative_to(root)), 'scenarioId':work['scenarioId'], 'iteration':work['iteration'],
                     'presentedFps':None,'gpuDurationP95Ms':None,'warnings':[]}
            session = 'blur-'+str(os.getpid())+'-'+hashlib.sha256(str(trace).encode()).hexdigest()[:8]
            server = None
            server_log = (artifacts/(trace.stem+'-server.log')).open('w',encoding='utf-8')
            # One warm trace processor per trace, then query the private session repeatedly.
            def query(label, sql):
                sql_path = artifacts/(trace.stem+'-'+label+'.sql'); sql_path.write_text(sql,encoding='utf-8')
                p = subprocess.run([*executable,'query','--remote',session,'--format','csv','-f',str(sql_path)],
                                   capture_output=True, timeout=180)
                output = p.stdout.decode('utf-8',errors='replace')
                (artifacts/(trace.stem+'-'+label+'.csv')).write_text(output,encoding='utf-8')
                (artifacts/(trace.stem+'-'+label+'.stderr.txt')).write_text(p.stderr.decode(errors='replace'),encoding='utf-8')
                if p.returncode: raise RuntimeError(f'{label} query failed; see trace-analysis logs')
                return list(csv.DictReader(io.StringIO(output)))
            try:
                server = subprocess.Popen([*executable,'server','unix','--name',session,'--idle-timeout','90s',str(trace)],
                    stdout=server_log,stderr=subprocess.STDOUT,
                    creationflags=subprocess.CREATE_NO_WINDOW if os.name=='nt' else 0)
                deadline = time.monotonic()+45
                while True:
                    ready = subprocess.run([*executable,'query','--remote',session,'--format','csv','SELECT 1;'],capture_output=True,timeout=10)
                    if ready.returncode == 0: break
                    if server.poll() is not None or time.monotonic()>deadline: raise RuntimeError('Trace Processor session failed; see server log')
                    time.sleep(.25)
                tables = query('tables', "SELECT name FROM sqlite_master WHERE type IN ('table','view') AND (name GLOB '*frame*' OR name GLOB '*gpu*' OR name IN ('slice','track','process','stats','thread','thread_track','sched','counter','counter_track'));" )
                entry['availableTables'] = [r['name'] for r in tables]
                schemas = {}
                for table in ('actual_frame_timeline_slice','expected_frame_timeline_slice','slice','stats','counter_track','thread','sched','process'):
                    if table in entry['availableTables']:
                        schemas[table] = [r['name'] for r in query('schema-'+table, f'PRAGMA table_info({table});')]
                entry['schemas'] = schemas
                if {'name','ts','dur'}.issubset(schemas.get('slice',[])):
                    windows = query('window', "SELECT ts,dur FROM slice WHERE name='BlurLab.measurement' AND dur>0;")
                    entry['measurementWindows'] = windows
                    if len(windows)==1:
                        start=int(windows[0]['ts']); end=start+int(windows[0]['dur'])
                        required={'upid','layer_name','ts','dur','jank_type'}
                        if required.issubset(schemas.get('actual_frame_timeline_slice',[])):
                            sql=f"""SELECT p.name AS process_name, a.layer_name, a.jank_type, COUNT(*) AS slice_count,
                              SUM(CASE WHEN a.dur<0 THEN 1 ELSE 0 END) AS incomplete
                              FROM actual_frame_timeline_slice AS a JOIN process AS p ON p.upid=a.upid
                              WHERE p.name='com.yavin.parcelonmap' AND a.ts>={start} AND a.ts<{end}
                              GROUP BY p.upid,a.layer_name,a.jank_type;"""
                            entry['frameTimelineSurfaces']=query('surfaces',sql)
                        else: entry['warnings'].append('Actual FrameTimeline schema missing required surface/process columns')
                        if {'upid','ts','dur'}.issubset(schemas.get('expected_frame_timeline_slice',[])):
                            entry['expectedFrameTimeline']=query('expected',f"SELECT p.name,COUNT(*) AS expected_slices FROM expected_frame_timeline_slice AS e JOIN process AS p ON p.upid=e.upid WHERE p.name='com.yavin.parcelonmap' AND e.ts>={start} AND e.ts<{end} GROUP BY p.upid;")
                        if {'utid','ts','dur'}.issubset(schemas.get('sched',[])) and {'utid','upid','tid','name'}.issubset(schemas.get('thread',[])) and {'upid','pid','name'}.issubset(schemas.get('process',[])):
                            entry['uiRenderThreadRunning']=query('threads',f"SELECT t.name,SUM(MAX(0,MIN(s.ts+s.dur,{end})-MAX(s.ts,{start})))/1e6 AS running_ms FROM sched AS s JOIN thread AS t ON t.utid=s.utid JOIN process AS p ON p.upid=t.upid WHERE p.name='com.yavin.parcelonmap' AND (t.tid=p.pid OR t.name='RenderThread') AND s.ts<{end} AND s.ts+s.dur>{start} GROUP BY t.utid;")
                    else: entry['warnings'].append('Missing or ambiguous complete steady-state marker')
                if {'name','value','severity'}.issubset(schemas.get('stats',[])):
                    entry['traceHealth']=query('health', "SELECT name,value,severity FROM stats WHERE severity IN ('data_loss','error') AND value>0;")
                if {'name'}.issubset(schemas.get('counter_track',[])):
                    entry['gpuCounterTracks']=query('gpu-counters', "SELECT name FROM counter_track WHERE lower(name) GLOB '*gpu*';")
                entry['status']='ANALYZED'
                entry['warnings'].append('Surface inventory is not deduplicated presentation evidence; presented FPS and GPU duration remain unavailable')
            except (RuntimeError, OSError, ValueError, subprocess.TimeoutExpired) as error:
                entry['status']='UNAVAILABLE'; entry['warnings'].append(str(error))
            finally:
                if server is not None:
                    try:
                        subprocess.run([*executable,'server','kill',session],stdout=server_log,stderr=subprocess.STDOUT,timeout=15)
                        server.wait(timeout=15)
                    except (subprocess.TimeoutExpired,OSError):
                        if server.poll() is None: server.terminate()
                server_log.close()
            results.append(entry)
    write(root/'trace-analysis.json',{'schemaVersion':1,'processor':str(processor),'traces':results,
        'status':'ANALYZED' if results and all(r['status']=='ANALYZED' for r in results) else 'PARTIAL_OR_UNAVAILABLE'})
