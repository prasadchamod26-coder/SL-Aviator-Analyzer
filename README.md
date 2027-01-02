# SL Aviator Analyzer

An Android-focused research project for recording Aviator round history and evaluating statistical signals. It does **not** promise or guarantee prediction of future outcomes or winnings.

## Current status

Python research foundation: descriptive statistics, CSV import/export helpers, chronological out-of-sample frequency backtesting, a standard-library walk-forward ridge-regression research candidate, automated tests, and CI. Native Android UI and consent-based data capture remain planned.

## Principles

- No claims of guaranteed prediction or fixed winning accuracy.
- Historical outcomes may be independent; apparent patterns can be noise.
- Evaluate methods on chronological, held-out data against simple baselines.
- Show uncertainty and abstain when evidence is weak.
- Use only data the user is authorized to access. No credential collection, private endpoint scraping, or bypassing platform controls.

## Run locally

Requires Python 3.11+.

```bash
python -m unittest discover -s tests -v
python -m aviator_analyzer
```

Enter one multiplier per line (for example `1.24`, `2.10`, `10.50`). Type `done` to analyze or `quit` to exit.

## Python API examples

```python
from aviator_analyzer.csv_io import load_multipliers_csv
from aviator_analyzer.backtest import backtest_recent_frequency
from aviator_analyzer.ml_research import walk_forward_ml

history = load_multipliers_csv(open("rounds.csv", encoding="utf-8").read())
frequency_report = backtest_recent_frequency(history, threshold=2.0, min_history=30, window_size=30)
ml_report = walk_forward_ml(history, min_train_rounds=80)
print(frequency_report)
print(ml_report)
```

CSV files must include a `multiplier` header. An optional timestamp column is allowed; rows are evaluated in their supplied order.

## Project layout

- `aviator_analyzer/engine.py` — validated descriptive statistics.
- `aviator_analyzer/backtest.py` — rolling frequency vs expanding-history baseline, with no future-data leakage.
- `aviator_analyzer/ml_research.py` — standardized ridge regression in log-multiplier space, evaluated with strict walk-forward testing against a trailing-median baseline.
- `aviator_analyzer/csv_io.py` — manual CSV import/export.
- `tests/` — automated tests.
- `.github/workflows/tests.yml` — CI test workflow.

## Roadmap

1. [x] Validate and analyze manually entered history.
2. [x] Add chronological backtesting and baseline comparisons.
3. [x] Add an isolated walk-forward ML research candidate; integration remains blocked unless it beats baseline on untouched data.
4. [ ] Obtain a sufficiently large, authorized, ordered round-history export and validate duplicates, missing values, and chronology.
5. [ ] Build native Android interface and local history storage for transparent research results.
6. [ ] Connect only documented, authorized data sources.

## Disclaimer

This is an experimental statistics tool, not a betting recommendation. Backtest results are not proof of a future edge. Do not stake money based on its output. Never risk money you cannot afford to lose.
