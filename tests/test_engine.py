import unittest

from aviator_analyzer.backtest import backtest_recent_frequency
from aviator_analyzer.csv_io import load_multipliers_csv, multipliers_to_csv
from aviator_analyzer.engine import analyze, chronological_split, validate_multipliers


class EngineTests(unittest.TestCase):
    def test_summary(self):
        report = analyze([1.2, 2.0, 5.0, 12.0])
        self.assertEqual(report["count"], 4)
        self.assertEqual(report["minimum"], 1.2)
        self.assertAlmostEqual(report["below_2x_rate"], 0.25)
        self.assertIn("No reliable next-round edge", report["interpretation"])

    def test_invalid_values_rejected(self):
        for value in [0.9, float("inf"), float("nan"), "bad"]:
            with self.subTest(value=value), self.assertRaises(ValueError):
                validate_multipliers([value])

    def test_empty_history_rejected(self):
        with self.assertRaises(ValueError):
            analyze([])

    def test_split_preserves_time_order(self):
        train, test = chronological_split([1, 2, 3, 4, 5], 0.4)
        self.assertEqual(train, [1.0, 2.0, 3.0])
        self.assertEqual(test, [4.0, 5.0])

    def test_backtest_uses_out_of_sample_rounds(self):
        data = [1.5, 2.5] * 20
        report = backtest_recent_frequency(data, min_history=10, window_size=6)
        self.assertEqual(report["evaluation"]["observations"], 30)
        self.assertEqual(report["expanding_baseline"]["observations"], 30)
        self.assertGreaterEqual(report["evaluation"]["brier_score"], 0)
        self.assertLessEqual(report["evaluation"]["brier_score"], 1)
        self.assertIn("Past performance", report["warning"])

    def test_backtest_rejects_short_history(self):
        with self.assertRaises(ValueError):
            backtest_recent_frequency([1.2, 1.4, 2.0], min_history=5)

    def test_csv_round_trip(self):
        data = load_multipliers_csv("timestamp,multiplier\\n2026-01-01,1.2\\n2026-01-02,3.4\\n")
        self.assertEqual(data, [1.2, 3.4])
        self.assertEqual(load_multipliers_csv(multipliers_to_csv(data)), data)

    def test_csv_requires_multiplier_header(self):
        with self.assertRaises(ValueError):
            load_multipliers_csv("value\\n1.2\\n")


if __name__ == "__main__":
    unittest.main()
