"""Leakage-safe walk-forward ML research for next-round multiplier regression.

Uses a small ridge model implemented with the Python standard library so the
research workflow runs without external ML dependencies. It is a benchmark,
not a betting signal. Every forecast is fitted only on earlier rounds.
"""
from __future__ import annotations

from math import exp, isfinite, log, sqrt
from statistics import median
from typing import Iterable

from .engine import validate_multipliers


def _features(history: list[float]) -> list[float]:
    if len(history) < 20:
        raise ValueError("At least 20 prior rounds are required for features.")
    logs = [log(x) for x in history]
    out: list[float] = []
    for size in (1, 2, 3, 5, 10, 20):
        out.append(logs[-size])
    for size in (5, 10, 20):
        window = logs[-size:]
        avg = sum(window) / size
        variance = sum((x - avg) ** 2 for x in window) / size
        out.extend((avg, sqrt(variance)))
    for size in (10, 20):
        window = history[-size:]
        out.append(sum(x < 2.0 for x in window) / size)
        out.append(sum(x < 1.5 for x in window) / size)
    return out


def _fit_predict(rows: list[list[float]], targets: list[float], row: list[float], ridge: float = 2.0) -> float:
    width = len(row)
    means = [sum(x[j] for x in rows) / len(rows) for j in range(width)]
    scales = []
    for j in range(width):
        variance = sum((x[j] - means[j]) ** 2 for x in rows) / len(rows)
        scales.append(sqrt(variance) or 1.0)
    x_train = [[(x[j] - means[j]) / scales[j] for j in range(width)] for x in rows]
    x_new = [(row[j] - means[j]) / scales[j] for j in range(width)]
    y_mean = sum(targets) / len(targets)
    weights = [0.0] * width
    # Deterministic batch gradient descent on standardized data.
    learning_rate = 0.03
    for _ in range(700):
        gradients = [0.0] * width
        for x, target in zip(x_train, targets):
            error = sum(w * v for w, v in zip(weights, x)) + y_mean - target
            for j in range(width):
                gradients[j] += error * x[j] / len(targets)
        for j in range(width):
            weights[j] -= learning_rate * (gradients[j] + ridge * weights[j] / len(targets))
    return y_mean + sum(w * v for w, v in zip(weights, x_new))


def walk_forward_ml(values: Iterable[float], *, min_train_rounds: int = 80, evaluation_start: int | None = None) -> dict:
    """Compare ridge regression with a trailing-median baseline on future rounds."""
    data = validate_multipliers(values)
    if min_train_rounds < 40:
        raise ValueError("min_train_rounds must be at least 40.")
    if len(data) < min_train_rounds + 21:
        raise ValueError(f"Need at least {min_train_rounds + 21} rounds; received {len(data)}.")
    start = max(min_train_rounds + 20, evaluation_start or 0)
    if start >= len(data):
        raise ValueError("No holdout rounds remain after evaluation_start.")

    errors_ml: list[float] = []
    errors_base: list[float] = []
    absolute_ml: list[float] = []
    absolute_base: list[float] = []
    for index in range(start, len(data)):
        # Each training row predicts a historical target from strictly prior data.
        rows: list[list[float]] = []
        targets: list[float] = []
        for target_index in range(20, index):
            rows.append(_features(data[:target_index]))
            targets.append(log(data[target_index]))
        prediction_log = _fit_predict(rows, targets, _features(data[:index]))
        prediction = exp(max(-20.0, min(20.0, prediction_log)))
        baseline = median(data[max(0, index - 30):index])
        actual = data[index]
        errors_ml.append(abs(log(prediction) - log(actual)))
        errors_base.append(abs(log(baseline) - log(actual)))
        absolute_ml.append(abs(prediction - actual))
        absolute_base.append(abs(baseline - actual))

    ml_mae = sum(errors_ml) / len(errors_ml)
    base_mae = sum(errors_base) / len(errors_base)
    improvement = (base_mae - ml_mae) / base_mae if base_mae else 0.0
    return {
        "model": "standardized_ridge_log_regression",
        "baseline": "trailing_30_round_median",
        "training_policy": "walk-forward; each forecast uses earlier rounds only",
        "evaluation_rounds": len(errors_ml),
        "first_evaluation_index": start,
        "log_mae": ml_mae,
        "baseline_log_mae": base_mae,
        "log_mae_improvement_fraction": improvement,
        "multiplier_mae": sum(absolute_ml) / len(absolute_ml),
        "baseline_multiplier_mae": sum(absolute_base) / len(absolute_base),
        "candidate_pass": improvement >= 0.03,
        "interpretation": (
            "ML candidate beat the baseline by at least 3% on this chronological holdout; "
            "repeat on a larger untouched dataset before integration."
            if improvement >= 0.03 else
            "ML candidate did not beat the baseline by the required 3%; do not integrate it."
        ),
        "warning": "Small-sample results are unstable. This is not a probability of winning or a betting recommendation.",
    }
