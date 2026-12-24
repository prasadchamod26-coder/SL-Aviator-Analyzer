"""Dependency-free descriptive statistics; no next-round prediction claims."""
from __future__ import annotations
from collections import Counter
from math import isfinite, sqrt
from statistics import mean, median
from typing import Iterable


def validate_multipliers(values: Iterable[float]) -> list[float]:
    result: list[float] = []
    for value in values:
        try:
            number = float(value)
        except (TypeError, ValueError) as exc:
            raise ValueError(f"Invalid multiplier: {value!r}") from exc
        if not isfinite(number) or number < 1.0:
            raise ValueError(f"Multiplier must be finite and >= 1.0: {value!r}")
        result.append(number)
    return result


def analyze(values: Iterable[float]) -> dict:
    data = validate_multipliers(values)
    if not data:
        raise ValueError("Add at least one valid multiplier.")
    buckets = Counter("below_2x" if x < 2 else "2x_to_5x" if x < 5 else "5x_to_10x" if x < 10 else "10x_plus" for x in data)
    n = len(data)
    rate = buckets["below_2x"] / n
    se = sqrt(rate * (1 - rate) / n)
    recent = data[-20:]
    return {
        "count": n, "mean": mean(data), "median": median(data),
        "minimum": min(data), "maximum": max(data), "buckets": dict(buckets),
        "below_2x_rate": rate,
        "below_2x_approx_95pct": [max(0.0, rate - 1.96 * se), min(1.0, rate + 1.96 * se)],
        "recent_count": len(recent), "recent_mean": mean(recent),
        "interpretation": "Descriptive history only. No reliable next-round edge has been established.",
    }


def chronological_split(values: Iterable[float], test_fraction: float = 0.2) -> tuple[list[float], list[float]]:
    data = validate_multipliers(values)
    if not 0 < test_fraction < 1:
        raise ValueError("test_fraction must be between 0 and 1")
    if len(data) < 2:
        raise ValueError("At least two observations are required")
    cut = max(1, min(len(data) - 1, int(len(data) * (1 - test_fraction))))
    return data[:cut], data[cut:]
