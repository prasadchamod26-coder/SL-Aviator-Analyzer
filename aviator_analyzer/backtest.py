"""Chronological, out-of-sample evaluation of a simple frequency baseline.

This module measures whether a recent-window frequency estimate improves on
an expanding-history prevalence baseline. It is a research diagnostic, not a
betting signal or evidence that future rounds are predictable.
"""
from __future__ import annotations

from math import isfinite
from typing import Iterable

from .engine import validate_multipliers


def _scores(probabilities: list[float], outcomes: list[int]) -> dict:
    if not probabilities:
        raise ValueError("Not enough observations for an out-of-sample test.")
    predictions = [int(p >= 0.5) for p in probabilities]
    correct = sum(p == y for p, y in zip(predictions, outcomes))
    brier = sum((p - y) ** 2 for p, y in zip(probabilities, outcomes)) / len(outcomes)
    return {
        "observations": len(outcomes),
        "accuracy_at_50pct": correct / len(outcomes),
        "brier_score": brier,
        "mean_forecast_probability": sum(probabilities) / len(probabilities),
        "observed_event_rate": sum(outcomes) / len(outcomes),
    }


def backtest_recent_frequency(
    values: Iterable[float],
    *,
    threshold: float = 2.0,
    min_history: int = 30,
    window_size: int = 30,
) -> dict:
    """Compare rolling frequency with expanding-history prevalence.

    Each forecast uses only observations strictly earlier than the outcome
    being evaluated. No shuffling or future-data leakage is permitted.
    """
    data = validate_multipliers(values)
    if not isfinite(float(threshold)) or threshold <= 1:
        raise ValueError("threshold must be finite and greater than 1.0")
    if min_history < 2:
        raise ValueError("min_history must be at least 2")
    if window_size < 2:
        raise ValueError("window_size must be at least 2")
    if len(data) <= min_history:
        raise ValueError(f"Need more than {min_history} rounds; received {len(data)}.")

    rolling_probs: list[float] = []
    baseline_probs: list[float] = []
    outcomes: list[int] = []

    for index in range(min_history, len(data)):
        prior = data[:index]
        recent = prior[-window_size:]
        rolling_probs.append(sum(x < threshold for x in recent) / len(recent))
        baseline_probs.append(sum(x < threshold for x in prior) / len(prior))
        outcomes.append(int(data[index] < threshold))

    rolling = _scores(rolling_probs, outcomes)
    baseline = _scores(baseline_probs, outcomes)
    difference = rolling["brier_score"] - baseline["brier_score"]
    return {
        "threshold": float(threshold),
        "min_history": min_history,
        "window_size": window_size,
        "evaluation": rolling,
        "expanding_baseline": baseline,
        "brier_difference_vs_baseline": difference,
        "interpretation": (
            "Recent-window frequency scored better on this held-out sample."
            if difference < 0 else
            "Recent-window frequency did not outperform the expanding baseline on this sample."
            if difference > 0 else
            "Both methods had the same Brier score on this sample."
        ),
        "warning": "Past performance does not establish a predictive edge or guarantee future results.",
    }
