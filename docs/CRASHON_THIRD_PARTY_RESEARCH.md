# Crashon research integrations and source review

This Android application uses its own GameOnWorld Crashon API archive as the sole source of round outcomes. Third-party repositories are research references, not alternate data sources.

## Reviewed projects

1. `kbuika/aviator-logger-predictor` — OCR/screen capture, round logging, CSV and model evaluation ideas. The repository did not expose a LICENSE file during review. No source code is copied. Its desktop secondary-monitor OCR loop is not suitable for this Android/API-driven application.
2. `kakarla07/aviator-crash-analysis` — distribution, autocorrelation and chronological model evaluation research. No LICENSE file was found during review. No source code is copied. Its README reports near-zero lag autocorrelation and models failing on its own dataset; this is not evidence about GameOnWorld's separate Crashon implementation.
3. `side-quest-dev/aviator-verifier` — MIT-licensed SHA-512 provably-fair verifier. The MIT notice must accompany any copied substantial code. We have not copied its implementation because GameOnWorld's current Crashon API does not provide the seed inputs or confirm the same algorithm.
4. `Emretdeniz/Aviator-predictor` — OCR, Markov, LSTM/GRU, XGBoost and anomaly-detection ideas. No LICENSE file was found during review. No source code is copied. Desktop OCR and its model stack are not drop-in Android components.
5. `nocalc/Crash-Game-Prediction-Machine-Learning-Experiment-` — MIT-licensed OCR + RandomForest experiment. The MIT notice must accompany any copied substantial code. We have not copied its source; its RandomForest and OCR pipeline is not a drop-in Android implementation.

## Implemented in this branch

- The existing foreground-only Crashon API collector remains the only data source and continues storing unique round IDs locally.
- Existing Adaptive Learning, Forecast Intelligence, on-device ridge/EWMA research and Unified Forecast Engine remain in place. The Unified Forecast Engine now also evaluates the native Random Forest candidate against its own chronological holdout gate.
- Added a native Kotlin historical research suite: multiplier-band distribution, lag-1 autocorrelation, Markov band transitions and robust log-multiplier outlier diagnostics.
- Added native Kotlin random-forest regression research (8 shallow trees with bootstrap samples and randomized feature selection), evaluated with chronological calibration and untouched holdout stages.
- Added native gated recurrent sequence research for LSTM-style and GRU-style encoders with a fitted ridge readout, using the GameOnWorld chronological archive.
- Added native residual-boosted regression trees inspired by gradient boosting / XGBoost-style residual fitting. This is an independent compact Kotlin implementation, not the XGBoost library or copied source.
- Connected the recurrent and boosted-tree candidates to the Unified Forecast Engine alongside Random Forest.
- Added unit tests for minimum sample size, distributions, transitions, constant data, verifier availability safeguards and Random Forest baseline fallback.
- The dashboard explicitly states that provably-fair verification is unavailable until GameOnWorld documents/provides the relevant seed inputs and algorithm.
- No automated betting, stake sizing or bet execution is included.

## Not represented as complete

This branch does not include desktop OCR because the app already obtains official round outcomes directly from GameOnWorld's API; OCR would be a redundant, less reliable data path. The LSTM-style and GRU-style modules use fixed recurrent gates with a fitted ridge readout, not full backpropagation-through-time training or a third-party ML runtime. The gradient-boosted tree module is an independent compact Kotlin residual-boosting implementation, not the XGBoost library. Random Forest is also independently implemented. SHA-512 verification remains unavailable until GameOnWorld provides the seed inputs and confirms the exact algorithm. The five projects do not create five independent prediction signals that can guarantee the next crash point.

All model candidates must be evaluated on GameOnWorld's own chronological archive, with no random train/test shuffle and no leakage. If a model does not outperform the existing baseline on an untouched later holdout, the baseline remains selected. Historical correlation, Markov transition rates, anomaly flags and diagnostic confidence are not probabilities of winning.
