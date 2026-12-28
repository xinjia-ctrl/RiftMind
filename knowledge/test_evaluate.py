import unittest

import evaluate
import ablation


class RetrievalEvaluationTest(unittest.TestCase):
    def test_fixed_sets_are_well_formed_and_unique(self):
        for filename in ("cases.tsv", "paraphrases.tsv"):
            cases = evaluate.load_cases(filename)
            questions = [question for question, _ in cases]
            self.assertTrue(cases)
            self.assertEqual(len(questions), len(set(questions)))

    def test_intent_is_derived_from_target_document(self):
        self.assertEqual("对线", evaluate.intent("Gnar/vs/Camille/2"))
        self.assertEqual("禁用", evaluate.intent("DrMundo/ban/"))
        self.assertEqual("反选", evaluate.intent("DrMundo/pick/"))
        self.assertEqual("团战", evaluate.intent("Rumble/团战"))

    def test_metrics_keep_misses_in_mrr_denominator(self):
        result = evaluate.metrics([1, 2, 0, 6])
        self.assertEqual(1, result["top1"])
        self.assertEqual(2, result["top3"])
        self.assertEqual(3, result["recall6"])
        self.assertAlmostEqual((1 + 0.5 + 1 / 6) / 4, result["mrr"])


class AblationTest(unittest.TestCase):
    def test_non_hit_is_worse_than_sixth_and_paired_losses_are_visible(self):
        delta = ablation.paired([0, 1, 6, 1], [6, 0, 1, 1])
        self.assertEqual((2, 1, 1), tuple(delta[k] for k in ("improved", "worse", "unchanged")))
        self.assertEqual(delta["top1_gained"], delta["top1_lost"])
        with self.assertRaises(ValueError):
            ablation.paired([1, 2], [1])

    def test_paired_report_fails_closed(self):
        datasets = {"cases": [("question", "Gnar/ban/")]}
        rows = []
        for channel in ablation.CHANNELS:
            row = dict(dataset="cases", channel=channel, question="question",
                       target="Gnar/ban/", in_scope=True, model_called=True,
                       keyword_rank=1, vector_rank=0)
            for stage in ablation.STAGES:
                ids = ["Gnar/ban/0", "Gnar/打法"]
                if stage == "bge":
                    ids.reverse()
                row[stage + "_hits"] = ids
                row[stage] = ablation.rank_of(ids, row["target"])
            rows.append(row)
        report = ablation.analyze({"rows": rows, "rerank_ms": [40, 60]}, datasets)
        self.assertEqual(60, report["rerank_p95_ms"])
        self.assertEqual("lost_after_rerank", ablation.diagnose(rows[0], "bge"))
        self.assertEqual(1, report["sets"]["cases"]["changes"]["hybrid.rules -> hybrid.bge"]["worse"])
        for invalid in (rows[:1], rows + rows, [rows[0], dict(rows[1], bge=1)],
                        [rows[0], dict(rows[1], model_called=False)]):
            with self.assertRaises(ValueError):
                ablation.index_rows(invalid, datasets)

    def test_previous_report_pairs_by_label_and_detects_offsetting_changes(self):
        def case(question, rank):
            hits = ["Gnar/打法", "Gnar/连招"]
            if rank == 2:
                hits.reverse()
            return {"question": question, "target": "Gnar/打法",
                    "channels": {"hybrid": {"rules": rank, "rules_hits": hits}}}

        def report(*cases):
            return {"schema": 1, "sets": {"cases": {"cases": cases}}}

        old = report(case("a", 1), case("b", 2))
        new = report(case("b", 1), case("a", 2))
        diff = ablation.compare_previous(new, old, "hybrid.rules")["cases"]
        self.assertEqual(1, diff["top1_lost"])
        self.assertEqual(1, diff["top1_gained"])
        self.assertEqual("a", diff["regressions"][0]["question"])
        with self.assertRaises(ValueError):
            ablation.compare_previous(new, report(case("a", 1)), "hybrid.rules")

    def test_only_chosen_mode_on_fixed_set_blocks_release(self):
        scores = {"top1": 30, "top3": 32}
        report = {"sets": {"cases": {"n": 32, "metrics": {"hybrid.rules": scores}},
                           "paraphrases": {"n": 14, "metrics": {}}}}
        self.assertTrue(ablation.gate(report, "hybrid.rules"))
        scores["top3"] = 31
        self.assertFalse(ablation.gate(report, "hybrid.rules"))
        scores.update(top3=32, top1=29)
        self.assertFalse(ablation.gate(report, "hybrid.rules"))


if __name__ == "__main__":
    unittest.main()
