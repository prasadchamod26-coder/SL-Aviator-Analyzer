"""Safe CSV import helpers for manually exported round history."""
from __future__ import annotations

import csv
from io import StringIO
from typing import Iterable

from .engine import validate_multipliers


def load_multipliers_csv(text: str) -> list[float]:
    """Read a CSV with a required 'multiplier' header (case-insensitive)."""
    if not text.strip():
        raise ValueError("CSV file is empty.")
    reader = csv.DictReader(StringIO(text))
    if not reader.fieldnames:
        raise ValueError("CSV must contain a header row.")
    columns = {name.strip().lower(): name for name in reader.fieldnames if name}
    if "multiplier" not in columns:
        raise ValueError("CSV needs a 'multiplier' column.")
    values: list[float] = []
    for row_number, row in enumerate(reader, start=2):
        raw = (row.get(columns["multiplier"]) or "").strip()
        if not raw:
            continue
        try:
            values.append(float(raw))
        except ValueError as exc:
            raise ValueError(f"Invalid multiplier on CSV row {row_number}: {raw!r}") from exc
    return validate_multipliers(values)


def multipliers_to_csv(values: Iterable[float]) -> str:
    """Serialize validated values to a one-column CSV."""
    data = validate_multipliers(values)
    output = StringIO()
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(["multiplier"])
    writer.writerows([[value] for value in data])
    return output.getvalue()
