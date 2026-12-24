import unittest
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

if __name__ == "__main__":
    unittest.main()
