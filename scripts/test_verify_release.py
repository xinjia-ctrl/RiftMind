import json
import unittest
from unittest.mock import patch
import verify_release as checks


class VerificationTest(unittest.TestCase):
    def test_version_references(self):
        root = checks.ROOT
        version = json.loads((root/'web/package.json').read_text())['version']
        lock = json.loads((root/'web/package-lock.json').read_text())
        self.assertEqual(version, lock['version'])
        self.assertEqual(version, lock['packages']['']['version'])
        self.assertEqual(checks.JAR.name, f'riftmind-{version}.jar')
        self.assertIn(f'<version>{version}</version>', (root/'server/pom.xml').read_text())
        for file in ('web/browser.mjs','web/accounts.mjs','server/run.command',
                     'server/Dockerfile','docs/local-verification.md'):
            self.assertIn(checks.JAR.name,(root/file).read_text(),file)
        self.assertIn('!target/'+checks.JAR.name,(root/'server/.dockerignore').read_text().splitlines())
        for file in ('web/src/App.vue','docs/usage.md','docs/architecture.md','README.md'):
            self.assertIn(version.rsplit('.',1)[0],(root/file).read_text(),file)

    def test_catalog(self):
        data = json.loads((checks.ROOT/'server/src/main/resources/catalog.json').read_text())
        cases = list(checks.catalog_cases(data))
        self.assertGreaterEqual(len(cases), 300)
        known = {checks.normalize(line.split('\t')[0]) for p in (checks.ROOT/'knowledge').glob('*.tsv')
                 for line in p.read_text().splitlines()}
        for question, _ in cases:
            self.assertNotIn(checks.normalize(question), known)
            known.add(checks.normalize(question))

    def test_blind_validation(self):
        rows = [f'问题{i}\tGnar/打法' for i in range(100)]
        def load(data):
            return checks.blind_cases(data, ['纳尔三级'], {'Gnar/打法'})
        self.assertEqual(len(load(rows)), 100)
        for data in [rows[:-1], rows+['问题0？\tGnar/打法'], rows+['纳尔 3级\tGnar/打法'],
                     rows+['另一个问题\tUnknown/打法'], rows+['不完整']]:
            with self.assertRaises(ValueError):
                load(data)

    def test_first_source_and_private_labels(self):
        data = 'event: sources\ndata: [{"id":"Gnar/打法"},{"id":"Gnar/团战"}]\n\n'
        with self.assertRaises(RuntimeError):
            checks.first_source(data)
        with patch.object(checks,'request',return_value=data+'event: done\ndata: true\n\n') as send, \
                patch('builtins.print') as log:
            self.assertEqual(checks.evaluate(1000,[('问题','Gnar/团战')],True),dict(total=1,hits=0))
            send.assert_called_once_with(1000,'coach',{'question':'问题'})
            log.assert_not_called()

    def test_failure_is_not_fast_success(self):
        self.assertEqual(checks.percentile(list(range(1,101)),.95),95)
        def operation(i):
            if i==13:
                raise RuntimeError()
        stats=checks.measure(operation,20,2,1000)
        self.assertEqual(stats['errors'],1)
        self.assertFalse(stats['passed'])

    def test_integrated_rejects_stale_and_incomplete_results(self):
        from tempfile import TemporaryDirectory
        from pathlib import Path
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root/'browser-checks.json').write_text(json.dumps(dict(version='7',scenarios=list('abcdefg'))))
            with self.assertRaises(ValueError):
                checks.integrated(root, 'old')
            (root/'site/jacoco').mkdir(parents=True)
            (root/'site/jacoco/jacoco.xml').write_text('<report><counter type="LINE" covered="85" missed="15"/></report>')
            (root/'surefire-reports').mkdir()
            (root/'surefire-reports/TEST-demo.xml').write_text('<testsuite tests="2" skipped="1" errors="0" failures="0"/>')
            results = root/'coach-eval.tsv'
            base = 'dataset\tdirect\tcoach\ttotal\ncases\t48\t48\t48\nparaphrases\t26\t28\t28\n'
            results.write_text(base)
            self.assertFalse(checks.integrated(root, '7')['passed'])
            results.write_text(base+'routing\t23\t24\t24\n')
            self.assertTrue(checks.integrated(root, '7')['passed'])
