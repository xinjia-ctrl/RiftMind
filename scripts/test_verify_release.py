import json
import unittest
from unittest.mock import patch
import verify_release as checks
import benchmark_vector as vector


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

    def test_challenge_is_distinct_public_regression(self):
        path = checks.ROOT/'knowledge/challenge73.tsv'
        known = {checks.normalize(line.split('\t')[0]) for p in path.parent.glob('*.tsv')
                 if p!=path for line in p.read_text().splitlines()}
        rows = path.read_text().splitlines()
        self.assertGreaterEqual(len(rows),24)
        for line in rows:
            q, label = line.split('\t')
            self.assertNotIn(checks.normalize(q),known)
            known.add(checks.normalize(q))
            self.assertTrue(label)
        question, label = rows[0].split('\t')
        with self.assertRaisesRegex(ValueError,'第 1 行'):
            checks.blind_cases([rows[0]],[question],{label})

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
            result = checks.evaluate(1000,[('问题','Gnar/团战')],True)
            self.assertEqual((result['total'],result['hits']),(1,0))
            send.assert_called_once_with(1000,'coach',{'question':'问题'})
            log.assert_not_called()

    def test_blind_coverage_only_exposes_aggregates(self):
        cases = [('甲','Gnar/打法'),('乙','Gnar/打法'),('丙','Camille/vs/Gnar/1')]
        with patch.object(checks,'request',return_value='stream'), \
                patch.object(checks,'first_source',side_effect=['Gnar/打法','Gnar/团战','Camille/vs/Gnar/1']):
            result = checks.evaluate(1000,cases,True)
        self.assertEqual(result,dict(total=3,hits=2,distinct_labels=2,distinct_heroes=2,
            largest_label_count=2,groups=dict(guide=dict(total=2,hits=1),matchup=dict(total=1,hits=1))))

    def test_failure_is_not_fast_success(self):
        self.assertEqual(checks.percentile(list(range(1,101)),.95),95)
        def operation(i):
            if i==13:
                raise RuntimeError()
        stats=checks.measure(operation,20,2,1000)
        self.assertEqual(stats['errors'],1)
        self.assertFalse(stats['passed'])

    def test_vector_load_requires_hybrid_and_unique_queries(self):
        catalog = json.loads((checks.ROOT/'server/src/main/resources/catalog.json').read_text())
        questions = [q for q, _ in checks.catalog_cases(catalog)]
        def run(fallback):
            def response(port, question):
                return dict(mode='keyword' if question==fallback else 'hybrid', hits=['hit'])
            with patch.object(checks,'request',return_value=catalog), \
                    patch.object(vector,'search',side_effect=response) as search:
                stats = vector.benchmark(1234,2,100)
                requests = [call.args[1] for call in search.call_args_list]
                self.assertEqual(len(set(requests[-100:])),100)
                self.assertTrue(set(requests[:-100]).isdisjoint(requests[-100:]))
                return stats
        self.assertTrue(run(None)['passed'])
        failed = run(questions[3])
        self.assertEqual((failed['errors'],failed['fallbacks']),(1,1))
        self.assertFalse(failed['passed'])
        with self.assertRaises(RuntimeError):
            run(questions[-1])

    def test_integrated_rejects_stale_and_incomplete_results(self):
        from tempfile import TemporaryDirectory
        from pathlib import Path
        ev = checks.evidence
        version = json.loads((checks.ROOT/'web/package.json').read_text())['version']
        with TemporaryDirectory() as tmp, patch.object(ev,'source',return_value={'commit':'abc','source':'def'}):
            root = Path(tmp)
            jar = root/checks.JAR.name
            jar.write_bytes(b'build')
            (root/'site/jacoco').mkdir(parents=True)
            (root/'site/jacoco/jacoco.xml').write_text('<report><counter type="LINE" covered="85" missed="15"/></report>')
            suites = root/'surefire-reports'
            suites.mkdir()
            for name in checks.REQUIRED_SUITES:
                cases = [case for suite,case in checks.REQUIRED_CASES if suite==name] or ['demo']
                rows = ''.join(f'<testcase name="{case}"/>' for case in cases)
                (suites/f'TEST-{name}.xml').write_text(
                    f'<testsuite name="{name}" tests="{len(cases)}" skipped="0" errors="0" failures="0">{rows}</testsuite>')
            results = root/'coach-eval.tsv'
            base = 'dataset\tdirect\tcoach\ttotal\ncases\t48\t48\t48\nparaphrases\t26\t28\t28\n'
            results.write_text(base)
            for filename,ids in checks.SCENARIOS.items():
                (root/filename).write_text(json.dumps(dict(version=version,run='current',scenarios=sorted(ids))))
            def seal():
                data = dict(version=version,run='current',revision=ev.source(),build=ev.build_files(root,version),
                            browser={name:ev.digest(root/name) for name in ev.BROWSERS})
                (root/ev.MANIFEST).write_text(json.dumps(data))
            def rejects():
                with self.assertRaises(ValueError):
                    checks.integrated(root,version)
            seal()
            self.assertFalse(checks.integrated(root,version)['passed'])
            results.write_text(base+'routing\t23\t24\t24\n')
            rejects()
            seal()
            self.assertTrue(checks.integrated(root,version)['passed'])
            with patch.object(ev,'source',return_value={'commit':'new','source':'def'}):
                rejects()
            jar.write_bytes(b'other')
            rejects()
            jar.write_bytes(b'build')
            for filename in ev.BROWSERS:
                report = root/filename
                original = report.read_text()
                for update in [dict(version='old'),dict(run='previous'),dict(scenarios=list('abcdefgh'))]:
                    report.write_text(json.dumps({**json.loads(original),**update}))
                    seal()
                    rejects()
                report.write_text(original)
            smoke = suites/'TEST-riftmind.ExternalSmokeTest.xml'
            smoke.write_text(smoke.read_text().replace('name="mysqlCatalog"/>','name="mysqlCatalog"><skipped/></testcase>'))
            seal()
            rejects()
            smoke.unlink()
            seal()
            rejects()
