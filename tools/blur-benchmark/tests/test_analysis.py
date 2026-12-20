"""SYNTHETIC test inputs only. None of these numbers are device measurements."""
import copy
import json
import sys
import tempfile
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from analyze_results import percentile, parse_macro, snapshot_metrics, aggregate, compare, compatible_configs, comparison_differences, analyze, write
from run import compatible, work_plan, should_run


def synthetic_macro(cpu=(0,1,2,3), overrun=(-4,-2,0,2)):
    return {'benchmarks':[{'sampledMetrics':{'frameDurationCpuMs':{'runs':[list(cpu)]},
                                           'frameOverrunMs':{'runs':[list(overrun)]}}}]}


class AnalysisTest(unittest.TestCase):
    def test_percentile_interpolation(self):
        self.assertEqual(percentile([0,10],95),9.5)
        self.assertIsNone(percentile([],50))
    def test_parse_raw(self):
        r=parse_macro(synthetic_macro()); self.assertEqual(r['frameCount'],4)
        self.assertEqual(r['frameDurationCpuMs']['p50'],1.5)
        self.assertEqual(r['deadlineOverrunPercent'],25)
    def test_negative_and_zero(self):
        r=parse_macro(synthetic_macro([0],[-2])); self.assertEqual(r['frameDurationCpuMs']['p99'],0)
        self.assertEqual(r['frameOverrunMs']['p95'],-2)
        self.assertEqual(r['maximumOverrunMs'],-2)
    def test_missing(self):
        r=parse_macro({'benchmarks':[{}]}); self.assertIsNone(r['frameCount'])
        self.assertIsNone(r['frameDurationCpuMs']['p95'])
        self.assertIsNone(r['gpuDurationP95Ms'])
    def test_multiple_results_rejected(self):
        with self.assertRaises(ValueError): parse_macro({'benchmarks':[{},{}]})
    def test_aggregation_is_not_pooled(self):
        items=[{'metrics':parse_macro(synthetic_macro([1]))},{'metrics':parse_macro(synthetic_macro([5]*100))}]
        self.assertEqual(aggregate(items)['frameDurationCpuMs']['p95']['median'],3)
    def test_baseline_deltas(self):
        self.assertEqual(compare(12,10),{'difference':2,'relativePercent':20})
        self.assertIsNone(compare(0,0)['relativePercent'])
        self.assertIsNone(compare(-2,-4)['relativePercent'])
        self.assertEqual(compare(-2,-4)['difference'],2)
    def test_snapshot_identity_first_draw_and_boundary(self):
        sample={'id':0,'requestNs':10,'callbackNs':20,'success':True,'scaleStartNs':21,'scaleEndNs':23,'publishedNs':24,'firstDrawNs':30}
        r=snapshot_metrics({'startedNs':1,'endedNs':100,'samples':[sample]})
        self.assertEqual(r['requestToFirstDrawMs']['count'],1)
        self.assertEqual(r['callbackLatencyMs']['median'],.00001)
        sample.update(callbackNs=101,scaleStartNs=0,scaleEndNs=0,publishedNs=0,firstDrawNs=0)
        r=snapshot_metrics({'startedNs':1,'endedNs':100,'samples':[sample]})
        self.assertEqual(r['boundaryIncomplete'],1);self.assertEqual(r['callbacks'],0)
    def test_duplicate_or_negative_samples(self):
        r=snapshot_metrics({'startedNs':1,'endedNs':100,'samples':[{'id':0,'requestNs':10,'callbackNs':5}]})
        self.assertEqual(r['invalidSamples'],1)
    def test_unordered_pipeline_rejected(self):
        r=snapshot_metrics({'startedNs':1,'endedNs':100,'samples':[{'id':0,'requestNs':10,'callbackNs':30,'firstDrawNs':20}]})
        self.assertEqual(r['invalidSamples'],1)
    def test_negative_cpu_rejected(self):
        with self.assertRaises(ValueError): parse_macro(synthetic_macro([-1]))
    def test_resume_compatibility(self):
        saved={'sourceFingerprint':'a','compilationMode':'Full'}
        self.assertFalse(compatible(saved,saved));self.assertIn('sourceFingerprint',compatible(saved,{**saved,'sourceFingerprint':'b'}))
        for key in ('deviceIdentity','compilationMode','scenarios','iterations','durationSeconds','appApkSha256','testApkSha256'):
            self.assertIn(key,compatible(saved,{**saved,key:'changed'}))
    def test_resume_does_not_repeat_valid_work(self):
        self.assertFalse(should_run({'status':'COMPLETED'}))
        for state in ('PENDING','RUNNING','FAILED','INVALID'): self.assertTrue(should_run({'status':state}))
    def test_seeded_round_robin(self):
        p=work_plan(['A2','A4','A8'],3,42);self.assertEqual(p,work_plan(['A2','A4','A8'],3,42))
        for start in (0,3,6): self.assertEqual({x['iteration'] for x in p[start:start+3]},{start//3+1})
    def test_incompatible_geometry(self):
        self.assertEqual(compatible_configs({'viewport':[1,2]},{'viewport':[2,2]}),['viewport'])
    def test_only_intentional_pair_differences_allowed(self):
        self.assertFalse(comparison_differences('B7','B5',{'downsampling':4,'samplingMarginDp':72},{'downsampling':1,'samplingMarginDp':72}))
        self.assertEqual(comparison_differences('B7','B5',{'downsampling':4,'samplingMarginDp':0},{'downsampling':1,'samplingMarginDp':72}),['samplingMarginDp'])
    def test_invalid_and_exports(self):
        with tempfile.TemporaryDirectory() as directory:
            p=Path(directory); folder=p/'raw'/'synthetic';folder.mkdir(parents=True)
            write(p/'run-config.json',{'kind':'SMOKE','scenarios':['A4'],'durationSeconds':4})
            write(p/'progress.json',{'work':[{'scenarioId':'A4','iteration':1,'status':'COMPLETED','artifacts':'raw/synthetic'}]})
            write(folder/'synthetic-benchmarkData.json',synthetic_macro())
            write(folder/'session.json',{'effectiveConfig':{'ready':True,'issue':None,'hardwareAcceleration':True,'viewport':[1,2]},
                 'snapshot':{'startedNs':1,'endedNs':4_000_000_001,'samples':[]}})
            result=analyze(p);self.assertEqual(result['iterations'][0]['status'],'COMPLETED')
            self.assertTrue((p/'benchmark-report.md').exists());self.assertTrue((p/'benchmark-summary.csv').exists())
            self.assertIn('SMOKE',(p/'benchmark-report.md').read_text())
            write(folder/'synthetic-benchmarkData.json',{'benchmarks':[{}]})
            result=analyze(p);self.assertEqual(result['iterations'][0]['status'],'INVALID')
            self.assertEqual(read_json(p/'progress.json')['work'][0]['status'],'INVALID')


def read_json(path): return json.loads(path.read_text())
if __name__=='__main__': unittest.main()
