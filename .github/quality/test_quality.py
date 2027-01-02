import json
import tempfile
import unittest
from pathlib import Path

import gate
import metrics
import performance
import retry


class ReleaseChecks(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)

    def xml(self, name, result):
        (self.root / f'TEST-{name}.xml').write_text(
            f'<testsuite><testcase classname="com.sonnik.pin.ui.Screen" name="{name}">'
            f'{result}</testcase></testsuite>', encoding='utf-8')

    def test_require_execution_on_both_platforms(self):
        doc = '| shared | ui.Screen | add | Кнопка |'
        for stage in ['android', 'windows']:
            for result in ['<skipped/>', '<error/>', '<failure/>']:
                self.xml('add', result)
                with self.assertRaises(ValueError):
                    gate.verify(stage, doc, [self.root])
            self.xml('add', '')
            gate.verify(stage, doc, [self.root])
            with self.assertRaises(ValueError):
                gate.verify(stage, doc, [])
        with self.assertRaises(ValueError):
            gate.verify('exchange', doc, [self.root])

    def test_document(self):
        doc = Path('docs/REGRESSIONS.md').read_text(encoding='utf-8')
        for stage in ['android', 'windows', 'exchange', 'ui']:
            tests = gate.required(stage, doc)
            self.assertEqual(len(tests), len(set(tests)))

    def test_retry_only_known_infrastructure_errors(self):
        self.assertFalse(retry.retry('ui', [self.root]))
        self.xml('add', '<failure>CalledFromWrongThreadException</failure>')
        self.assertTrue(retry.retry('ui', [self.root]))
        self.xml('edit', '<failure>AssertionError</failure>')
        self.assertFalse(retry.retry('ui', [self.root]))
        self.assertTrue(retry.transient('load', 'Failed to fetch maven artifact, HTTP 429'))
        self.assertFalse(retry.transient('load', 'AssertionError: expected 429'))

    def test_missing_and_slow_measurements(self):
        sample = self.root / 'sample.tsv'
        for text in ['', 'Поиск\t5\t6', 'Поиск\t7\t6\nКалендарь\t1\t2\nPin.zip\t0\t1']:
            sample.write_text(text, encoding='utf-8')
            with self.assertRaises(ValueError):
                metrics.load_timings(sample, 'Android')

    def test_first_baseline(self):
        old = metrics.read_json(Path(__file__).with_name('baseline-1.36.json'))
        self.assertEqual('1.36', old['version'])
        self.assertEqual(38, sum(name.endswith(', мс') for name in old['values']))
        self.assertEqual(3, sum(name.endswith(', байт') for name in old['values']))

    def test_measurements_and_baseline(self):
        for folder in ['android', 'windows', 'load']:
            (self.root / folder).mkdir()
        for file in ['android/apk.bytes', 'windows/zip.bytes', 'windows/msi.bytes']:
            (self.root / file).write_text('1234')
        for file in ['android.json', 'windows/windows.json']:
            (self.root / file).write_text(json.dumps(dict(start_ms=500, pss_kib=3, working_set_kib=4)))
        for file in ['android', 'windows']:
            (self.root / 'load' / (file + '.tsv')).write_text(
                'Поиск\t3\t6\nКалендарь\t1\t2\nPin.zip\t0\t1', encoding='utf-8')
        (self.root / 'load/store.tsv').write_text('старт\t5\t7\nправка\t0\t1', encoding='utf-8')
        data = metrics.measurements(self.root)
        self.assertEqual(len(data), 15)
        self.assertNotIn('⚠️', metrics.compare(data, data))
        self.assertNotIn('⚠️', metrics.compare({'A, мс': 4}, {'A, мс': 1}))
        self.assertIn('⚠️', metrics.compare({'A, мс': 500}, {'A, мс': 400}))
        self.assertIn('—', metrics.compare({'A': 1}, {'A': 0}))
        old = metrics.previous_release(dict(tagName='v1.36', assets=[dict(name='Pin-1.36.apk', size=1000)]))
        self.assertEqual(old['values'], {'APK, байт': 1000})
        (self.root / 'android.json').write_text('{"start_ms":0,"pss_kib":1}')
        with self.assertRaises(ValueError):
            metrics.measurements(self.root)


class PerformanceChecks(unittest.TestCase):
    def test_thresholds(self):
        self.assertTrue(metrics.slower('Windows · прокрутка · P95, мс', 15, 12))
        self.assertFalse(metrics.slower('Windows · прокрутка · P95, мс', 10, 8))
        self.assertFalse(metrics.slower('Android · отклик поиска · медиана, мс', 129, 100))
        self.assertTrue(metrics.slower('Android · отклик поиска · медиана, мс', 130, 100))
        self.assertFalse(metrics.slower('Открытие, мс', 900, 800))
        self.assertFalse(metrics.slower('Память', 90, None))

    def test_frames(self):
        block = """---PROFILEDATA---
Flags,IntendedVsync,FrameCompleted
0,1,10000001
0,2,9223372036854775807
1,3,20000000
0,4,0
---PROFILEDATA---"""
        self.assertEqual(list(performance.android_frames(block * 2)), [10])
        self.assertEqual(performance.samples('A', range(1, 21))['A · P95, мс'], 19)
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            xml = '<root><node text="Found: 56"/><node text="Scrollrow1"/></root>'
            (root / 'list.xml').write_text(xml)
            (root / 'moved.xml').write_text(xml.replace('row1', 'row7'))
            (root / 'search.txt').write_text('search_ms=5,4 1,2 2,3 4,1 3,5')
            (root / 'cold-start.txt').write_text('TotalTime: 291\n')
            for i in range(1, 6):
                (root / f'scroll-{i}.txt').write_text(block)
            signature, data = performance.android(root)
            self.assertEqual(signature[0], 'Found: 56')
            self.assertEqual(data['Android · холодный запуск, мс'], 291)
            self.assertEqual(data['Android · прокрутка · P95, мс'], 10)
            (root / 'moved.xml').write_text(xml)
            with self.assertRaises(ValueError):
                performance.android(root)

    def test_scroll_with_repeated_titles_requires_real_displacement(self):
        import contextlib
        import io
        with tempfile.TemporaryDirectory() as folder, contextlib.redirect_stderr(io.StringIO()) as warnings:
            root = Path(folder)
            def layout(y, count=56):
                return (f'<root><node text="Found: {count}"/><node text="Scroll"/>'
                        f'<node text="Read the report" bounds="[30,{y}][260,{y + 60}]"/></root>')
            (root / 'list.xml').write_text(layout(900))
            for invalid in [layout(900), layout(895), layout(1100), layout(300, 55)]:
                (root / 'moved.xml').write_text(invalid)
                with self.assertRaises(ValueError):
                    performance.scroll_signature(root, '')
            (root / 'moved.xml').write_text(layout(300))
            self.assertEqual(performance.scroll_signature(root, '')[0], 'Found: 56')
            self.assertIn('::warning::', warnings.getvalue())
