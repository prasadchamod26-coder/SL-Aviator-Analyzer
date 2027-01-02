import unittest

from aviator_analyzer.ml_research import walk_forward_ml


class MlResearchTests(unittest.TestCase):
    def test_requires_sufficient_history(self):
        with self.assertRaises(ValueError):
            walk_forward_ml([1.5, 2.0] * 20)

    def test_walk_forward_report_is_chronological_and_bounded(self):
        data = [1.1 + ((i * 17) % 90) / 10 for i in range(145)]
        report = walk_forward_ml(data, min_train_rounds=60)
        self.assertEqual(report["evaluation_rounds"], 145 - (60 + 20))
        self.assertEqual(report["training_policy"], "walk-forward; each forecast uses earlier rounds only")
        self.assertGreaterEqual(report["log_mae"], 0)
        self.assertGreaterEqual(report["baseline_log_mae"], 0)
        self.assertIsInstance(report["candidate_pass"], bool)

    def test_invalid_values_rejected(self):
        with self.assertRaises(ValueError):
            walk_forward_ml([1.2] * 80 + [float("nan")])


if __name__ == "__main__":
    unittest.main()
