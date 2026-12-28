import unittest

import evaluate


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


if __name__ == "__main__":
    unittest.main()
