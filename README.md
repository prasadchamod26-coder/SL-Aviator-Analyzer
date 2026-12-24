# SL Aviator Analyzer

An Android-focused research project for recording Aviator round history and evaluating statistical signals. It does **not** promise or guarantee prediction of future outcomes or winnings.

## Current status

Foundation stage: a local Python analysis engine and automated tests. Android UI, consent-based capture/import, and authorized data-source integrations are planned.

## Principles

- No claims of guaranteed prediction or fixed winning accuracy.
- Historical outcomes may be independent; apparent patterns can be noise.
- Evaluate strategies on chronological, held-out data against simple baselines.
- Show uncertainty and abstain when evidence is weak.
- Use only data the user is authorized to access. No credential collection, private endpoint scraping, or bypassing platform controls.

## Run the analyzer

Requires Python 3.11+.

```bash
python -m unittest discover -s tests -v
python -m aviator_analyzer
```

Enter one multiplier per line (for example `1.24`, `2.10`, `10.50`). Type `done` to analyze or `quit` to exit.

## Project layout

- `aviator_analyzer/` — transparent statistical calculations and CLI.
- `tests/` — automated tests.
- `.github/workflows/tests.yml` — CI test workflow.

## Roadmap

1. Validate and analyze manually imported history.
2. Add chronological backtesting and baseline comparisons.
3. Build Android interface and local history storage.
4. Add optional user-initiated screen capture/OCR with clear consent, if technically and legally appropriate.
5. Connect only documented, authorized data sources.

## Disclaimer

This is an experimental statistics tool, not a betting recommendation. Do not stake money based on its output. Never risk money you cannot afford to lose.
