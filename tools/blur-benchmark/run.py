"""Autonomous runner: Python 3 stdlib, Gradle wrapper, adb. Never uninstalls or clears data."""
import argparse
import contextlib
import datetime as dt
import hashlib
import json
import os
import random
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from analyze_results import analyze, read, write

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = 'com.yavin.parcelonmap'
TEST_PACKAGE = PACKAGE+'.macrobenchmark'
GROUPS = {'Image':['A2','A4','A11','A8'], 'List':['B2','B3','B5','B7'], 'Maps':['C2','C3','C5','C7']}


def utc():
    return dt.datetime.now(dt.timezone.utc).isoformat()


def digest(path):
    h = hashlib.sha256()
    with Path(path).open('rb') as f:
        for block in iter(lambda:f.read(1024*1024), b''): h.update(block)
    return h.hexdigest()


def command(args, log=None, timeout=300, check=True, env=None):
    result = subprocess.run([str(a) for a in args], cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            timeout=timeout, env=env)
    text = result.stdout.decode('utf-8', errors='replace')
    text = re.sub(r'AIza[\w-]{20,}', '[REDACTED_MAPS_KEY]', text)
    if log:
        Path(log).parent.mkdir(parents=True, exist_ok=True); Path(log).write_text(text, encoding='utf-8')
    if check and result.returncode:
        raise RuntimeError(f'{Path(str(args[0])).name} exited {result.returncode}; '+(f'see {log}' if log else text[-800:]))
    return text


def source_identity():
    revision = command(['git','rev-parse','HEAD']).strip()
    dirty = bool(command(['git','status','--porcelain']).strip())
    files = command(['git','-c','core.quotepath=false','ls-files','--cached','--others','--exclude-standard']).splitlines()
    h = hashlib.sha256()
    for name in sorted(set(files)):
        path = ROOT/name
        h.update(name.encode()); h.update(path.read_bytes() if path.is_file() else b'<deleted>')
    return {'gitRevision':revision, 'dirty':dirty, 'sourceFingerprint':h.hexdigest()}


def compatible(saved, current):
    keys = ('sourceFingerprint','deviceIdentity','compilationMode','scenarios','iterations','durationSeconds',
            'warmupSeconds','mapsWarmupSeconds','seed','kind','appApkSha256','testApkSha256')
    return [k for k in keys if saved.get(k) != current.get(k)]


def work_plan(scenarios, iterations, seed):
    rng = random.Random(seed); work = []
    for iteration in range(1, iterations+1):
        order = list(scenarios); rng.shuffle(order)
        work.extend({'scenarioId':s, 'iteration':iteration, 'status':'PENDING'} for s in order)
    return work


def should_run(work):
    return work['status'] != 'COMPLETED'


@contextlib.contextmanager
def suite_lock(folder):
    folder.mkdir(parents=True, exist_ok=True)
    handle = (folder/'suite.lock').open('a+b'); handle.seek(0); handle.write(b'0'); handle.flush(); handle.seek(0)
    try:
        if os.name == 'nt':
            import msvcrt
            msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
        else:
            import fcntl
            fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except OSError:
        handle.close(); raise RuntimeError('Another Blur benchmark suite is running')
    try: yield
    finally:
        handle.seek(0)
        if os.name == 'nt': msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
        else: fcntl.flock(handle, fcntl.LOCK_UN)
        handle.close()


def sdk_path():
    for name in ('ANDROID_HOME','ANDROID_SDK_ROOT'):
        if os.environ.get(name) and Path(os.environ[name]).is_dir(): return Path(os.environ[name])
    local = ROOT/'local.properties'
    if local.exists():
        match = re.search(r'^sdk.dir=(.+)$', local.read_text(), re.M)
        if match: return Path(match[1].strip().replace('\\:', ':').replace('\\\\', '\\'))
    adb = shutil.which('adb')
    if adb: return Path(adb).parent.parent
    raise RuntimeError('Android SDK not found: set ANDROID_HOME or sdk.dir')


def apk_path(module):
    metadata = next((ROOT/module/'build/outputs/apk/benchmark').glob('output-metadata.json'))
    return metadata.parent/read(metadata)['elements'][0]['outputFile']


def verify_manifests():
    a = '{http://schemas.android.com/apk/res/android}'
    app_file = next((ROOT/'app/build/intermediates/merged_manifests/benchmark').rglob('AndroidManifest.xml'))
    app = ET.parse(app_file).getroot(); application = app.find('application')
    if app.get('package') != PACKAGE or application.get(a+'debuggable', 'false') != 'false':
        raise RuntimeError('Target package/debuggable configuration mismatch')
    profileable = application.find('profileable')
    if profileable is None or profileable.get(a+'shell') != 'true': raise RuntimeError('Target is not profileable by shell')
    test_file = next((ROOT/'macrobenchmark/build/intermediates/merged_manifest/benchmark').rglob('AndroidManifest.xml'))
    test = ET.parse(test_file).getroot()
    if test.get('package') != TEST_PACKAGE or test.find('instrumentation').get(a+'targetPackage') != TEST_PACKAGE:
        raise RuntimeError('Macrobenchmark must be self-instrumenting, outside target process')


def cert(apksigner, apk, log):
    text = command([apksigner,'verify','--print-certs',apk], log)
    return re.findall(r'certificate SHA-256 digest: (\S+)', text)


class Device:
    def __init__(self, adb, serial): self.adb, self.serial = adb, serial
    def call(self, *args, **kwargs): return command([self.adb,'-s',self.serial,*args], **kwargs)
    def shell(self, *args, **kwargs): return self.call('shell',*args, **kwargs)
    def info(self):
        def prop(k): return self.shell('getprop',k).strip()
        display = self.shell('dumpsys','display')
        battery = self.shell('dumpsys','battery')
        thermal = self.shell('dumpsys','thermalservice')
        status = re.search(r'Thermal Status:\s*(\d+)', thermal, re.I)
        input_info = self.shell('dumpsys','input')
        rotation = re.search(r'Viewport INTERNAL: displayId=0[^\n]*?orientation=(\d+)',input_info)
        if rotation is None: rotation = re.search(r'SurfaceOrientation:\s*(\d+)',input_info)
        return {'timestamp':utc(), 'serial':self.serial, 'model':prop('ro.product.model'),
                'api':int(prop('ro.build.version.sdk')), 'buildFingerprint':prop('ro.build.fingerprint'),
                'resolution':self.shell('wm','size').strip(), 'density':self.shell('wm','density').strip(),
                'rotation':int(rotation[1]) if rotation else None,
                'activeDisplayMode':[s.strip() for s in display.splitlines() if 'mActiveModeId=' in s or 'mActiveSfDisplayMode=' in s][:4],
                'observedRefreshRate':sorted(set(float(v) for v in re.findall(r'\brenderFrameRate[= ]+([0-9.]+)',display,re.I))),
                'refreshRateSource':'dumpsys display renderFrameRate candidates sampled before/after; not presented FPS',
                'thermalStatus':int(status[1]) if status else None,
                'battery':{k:re.search(r'^\s*'+k+r':\s*(.+)$',battery,re.M)[1] if re.search(r'^\s*'+k+r':\s*(.+)$',battery,re.M) else None
                           for k in ('level','temperature','AC powered','USB powered','Wireless powered')},
                'temperatureSource':'dumpsys battery temperature: tenths of degrees Celsius; not CPU/GPU'}
    def cooldown(self):
        deadline = time.monotonic()+300
        while True:
            info = self.info()
            if info['thermalStatus'] is None or info['thermalStatus'] < 3: return info
            if time.monotonic() > deadline: raise RuntimeError('Thermal status >= SEVERE after 5 minute cooldown')
            time.sleep(15)


def latest_run(base):
    choices = [p for p in base.iterdir() if p.is_dir() and (p/'run-config.json').exists()]
    if not choices: raise RuntimeError('No saved run; specify -RunDirectory')
    return max(choices, key=lambda p:p.stat().st_mtime)


def main():
    parser = argparse.ArgumentParser()
    for flag in ('Smoke','Resume','AnalyzeOnly','DiscardNewTraces'): parser.add_argument('--'+flag, action='store_true')
    for flag in ('Group','Scenarios','RunDirectory','DeviceSerial','TraceProcessor'): parser.add_argument('--'+flag)
    for flag in ('Iterations','DurationSeconds','WarmupSeconds','Seed'): parser.add_argument('--'+flag, type=int)
    args = parser.parse_args(); base = ROOT/'build/blur-benchmark'
    with suite_lock(base):
        if args.AnalyzeOnly:
            run = Path(args.RunDirectory).resolve() if args.RunDirectory else latest_run(base)
            analyze(run); trace_analysis(run,args.TraceProcessor); analyze(run); print(f'Analysis: {run}'); return 0
        saved = None
        if args.Resume:
            run = Path(args.RunDirectory).resolve() if args.RunDirectory else latest_run(base); saved = read(run/'run-config.json')
        else:
            run = base/(dt.datetime.now(dt.timezone.utc).strftime('%Y%m%dT%H%M%S')+'-'+os.urandom(3).hex()); run.mkdir()
        if not re.fullmatch(r'[A-Za-z0-9_.-]+', run.name): raise RuntimeError('Run directory basename must contain only letters, numbers, dot, dash or underscore')
        logs = run/'logs'; logs.mkdir(exist_ok=True)
        sdk = sdk_path(); adb = sdk/'platform-tools'/('adb.exe' if os.name=='nt' else 'adb')
        devices = [s.split()[0] for s in command([adb,'devices']).splitlines()[1:] if s.endswith('\tdevice')]
        serial = args.DeviceSerial or (saved and saved['deviceIdentity']['serial']) or (devices[0] if len(devices)==1 else None)
        if serial not in devices: raise RuntimeError('Select exactly one authorized device with -DeviceSerial; unlock it')
        device = Device(adb,serial); info = device.info()
        if info['api'] < 33: raise RuntimeError('Progressive suite needs API 33+; app minSdk is unchanged')
        if info['rotation'] != 0: raise RuntimeError('Hold device in portrait; actual SurfaceOrientation must be 0')
        policy = device.shell('dumpsys','window','policy')
        if re.search(r'(?:isStatusBarKeyguard|mShowingLockscreen|showing)=(?:true)',policy):
            raise RuntimeError('Device is locked; unlock it manually, then Resume')
        if shutil.disk_usage(ROOT).free < 3*1024**3: raise RuntimeError('Need at least 3 GiB free for APKs and traces')
        kind = 'SMOKE' if args.Smoke else saved['kind'] if saved else 'FULL'
        scenarios = (args.Scenarios.split(',') if args.Scenarios else GROUPS.get(args.Group.title()) if args.Group else
                     saved['scenarios'] if saved else ['A4','B5','C7'] if kind=='SMOKE' else sum(GROUPS.values(),[]))
        known = sum(GROUPS.values(),[])+['A2_OFFSCREEN']
        if not scenarios or any(s not in known for s in scenarios): raise RuntimeError('Unknown scenario selection')
        iterations = args.Iterations or (saved and saved['iterations']) or (1 if kind=='SMOKE' else 3)
        duration = args.DurationSeconds or (saved and saved['durationSeconds']) or (4 if kind=='SMOKE' else 15)
        warmup = args.WarmupSeconds or (saved and saved['warmupSeconds']) or (2 if kind=='SMOKE' else 5)
        seed = args.Seed if args.Seed is not None else saved['seed'] if saved else 42
        if not 1 <= iterations <= 100 or not 3 <= duration <= 60 or not 2 <= warmup <= 60: raise RuntimeError('Parameters out of range')
        if kind=='SMOKE' and (iterations!=1 or duration>5 or warmup>3 or any(s not in ['A4','B5','C7'] for s in scenarios)):
            raise RuntimeError('SMOKE limited to A4/B5/C7, one iteration, 3-5 s measurement, 2-3 s warmup')
        if kind=='FULL' and warmup < 5: raise RuntimeError('Full suite requires warmup >= 5 s')
        # Use installed Java; the PowerShell entry point can inherit the user's JAVA_HOME.
        env = os.environ.copy()
        if env.get('JAVA_HOME'): env['PATH'] = str(Path(env['JAVA_HOME'])/'bin')+os.pathsep+env.get('PATH','')
        java = Path(env['JAVA_HOME'])/'bin'/('java.exe' if os.name=='nt' else 'java') if env.get('JAVA_HOME') else shutil.which('java')
        if java is None: raise RuntimeError('Java not found: set JAVA_HOME to a valid JDK')
        command([java,'-version'], logs/'java.log', env=env)
        gradle = ROOT/('gradlew.bat' if os.name=='nt' else 'gradlew')
        print('Building benchmark APKs (full logs on disk)...', flush=True)
        command([gradle,'--gradle-user-home',ROOT/'.gradle',':app:assembleBenchmark',':macrobenchmark:assembleBenchmark','--console','plain'],
                logs/'build.log', timeout=1200, env=env)
        app, test = apk_path('app'), apk_path('macrobenchmark')
        verify_manifests()
        config = {**source_identity(), 'schemaVersion':1, 'kind':kind, 'scenarios':scenarios, 'iterations':iterations,
                  'durationSeconds':duration, 'warmupSeconds':warmup, 'seed':seed, 'compilationMode':'Full',
                  'deviceIdentity':{k:info[k] for k in ('serial','model','api','buildFingerprint','resolution','density','rotation')},
                  'appApkSha256':digest(app), 'testApkSha256':digest(test), 'r8':False,
                  'mapsWarmupSeconds': max(warmup,duration) if kind=='FULL' else warmup,
                  'applicationVersion': re.search(r'versionName\s*=\s*"([^"]+)"',(ROOT/'app/build.gradle.kts').read_text())[1],
                  'composeBom':re.search(r'composeBom = "([^"]+)"',(ROOT/'gradle/libs.versions.toml').read_text())[1]}
        if saved:
            mismatch = compatible(saved, config)
            if mismatch: raise RuntimeError('Resume incompatible: '+', '.join(mismatch))
            config = saved; progress = read(run/'progress.json')
            analyze(run); progress = read(run/'progress.json')
        else:
            config.update(runId=run.name, startedAt=utc()); write(run/'run-config.json',config)
            progress = {'work':work_plan(scenarios,iterations,seed)}; write(run/'progress.json',progress)
        write(run/'device-info.json',info)
        tools = sorted((sdk/'build-tools').glob('*'), key=lambda p:tuple(int(v) for v in re.findall(r'\d+',p.name)))
        signer = tools[-1]/('apksigner.bat' if os.name=='nt' else 'apksigner')
        original = device.shell('pm','path',PACKAGE).strip()
        backup = run/'original-app.apk'; had_original = bool(original)
        if had_original:
            base_apk = next((s.removeprefix('package:') for s in original.splitlines() if s.endswith('/base.apk')),None)
            if not base_apk or len(original.splitlines()) != 1: raise RuntimeError('Split install: safe backup/restore not supported; no installation attempted')
            # Keep the first backup across Resume, never overwrite it with a benchmark build.
            if not backup.exists(): device.call('pull',base_apk,backup,log=logs/'backup.log')
            original_cert = cert(signer,backup,logs/'original-signature.log')
            benchmark_cert = cert(signer,app,logs/'benchmark-signature.log')
            if not original_cert or not benchmark_cert or original_cert != benchmark_cert:
                raise RuntimeError('Signing mismatch: no app installation attempted; user data untouched')
        installed = False
        try:
            device.call('install','-r',app, log=logs/'install-app.log', timeout=180); installed = True
            device.call('install','-r','-t',test, log=logs/'install-test.log', timeout=180)
            for index in range(len(progress['work'])):
                work = progress['work'][index]
                if not should_run(work): continue
                before = device.cooldown()
                attempt = len(work.get('attempts',[]))+1
                name = f"{index+1:03d}-{work['scenarioId']}-i{work['iteration']}-attempt{attempt}"
                folder = run/'raw'/name; folder.mkdir(parents=True)
                output = f'/sdcard/Android/media/{TEST_PACKAGE}/{run.name}/{name}'
                work.update(status='RUNNING',startedAt=utc(),artifacts=str(folder.relative_to(run)))
                work.pop('error',None); work.pop('warnings',None)
                work.setdefault('attempts',[]).append({'artifactDirectory':work['artifacts'],'startedAt':utc()})
                write(folder/'device-before.json',before); write(run/'progress.json',progress)
                print(f"{index+1}/{len(progress['work'])}: {work['scenarioId']} iteration {work['iteration']} ({kind})",flush=True)
                text = ''
                try:
                    text = device.shell('am','instrument','-w','-e','class','com.yavin.parcelonmap.macrobenchmark.BlurBenchmark',
                        '-e','scenario',work['scenarioId'],'-e','durationSeconds',str(duration),'-e','warmupSeconds',str(config['mapsWarmupSeconds'] if work['scenarioId'].startswith('C') else warmup),
                        '-e','additionalTestOutputDir',output,'-e','androidx.benchmark.output.enable','true',
                        f'{TEST_PACKAGE}/androidx.test.runner.AndroidJUnitRunner', log=logs/(name+'.log'),timeout=600)
                    if 'FAILURES!!!' in text or 'INSTRUMENTATION_FAILED' in text or 'OK (1 test)' not in text:
                        raise RuntimeError('Instrumentation did not report OK (1 test); see work log')
                    work['status'] = 'COMPLETED'
                except (RuntimeError, subprocess.TimeoutExpired) as error:
                    work['status'] = 'FAILED'; work['error'] = str(error)
                    if work['scenarioId'].startswith('C') and 'Missing blur_lab_ready' in text:
                        work['status'] = 'INVALID'; work['error'] = 'Maps source did not become ready; see instrumentation log'
                finally:
                    try:
                        device.call('pull',output+'/.',folder,log=logs/(name+'-pull.log'))
                        write(folder/'device-after.json',device.info())
                    except (RuntimeError, subprocess.TimeoutExpired) as error:
                        work['status']='FAILED'; work['error']='Artifact/device failure: '+str(error)
                    work['finishedAt']=utc(); write(run/'progress.json',progress)
                analyze(run); progress=read(run/'progress.json')
                progress['work'][index]['attempts'][-1].update(status=progress['work'][index]['status'],finishedAt=utc())
                write(run/'progress.json',progress)
                if args.DiscardNewTraces:
                    for trace in folder.rglob('*.perfetto-trace'): trace.unlink()
            trace_analysis(run,args.TraceProcessor)
        finally:
            if installed and had_original:
                write(run/'installation.json',{'originalRestored':False,'restorePending':True,'dataCleared':False,
                                               'backup':str(backup),'timestamp':utc()})
                device.shell('am','force-stop',TEST_PACKAGE,check=False)
                device.call('install','-r',backup,log=logs/'restore-original.log',timeout=180)
                write(run/'installation.json',{'originalRestored':True,'dataCleared':False,'restoredAt':utc()})
            elif installed:
                write(run/'installation.json',{'originalRestored':False,'reason':'No previous installation','dataCleared':False})
        result=analyze(run)
        print(f"Finished {kind}: {run}",flush=True)
        return 0 if all(w['status']=='COMPLETED' for w in result['iterations']) else 1


def trace_analysis(run, processor):
    from analyze_traces import analyze as traces
    traces(run, processor)


if __name__ == '__main__':
    try: sys.exit(main())
    except (Exception, KeyboardInterrupt) as error:
        print(f'ERROR: {error}',file=sys.stderr); sys.exit(1)
