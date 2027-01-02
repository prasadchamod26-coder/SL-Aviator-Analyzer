# Crashon research integrations and source review

This Android application uses its own GameOnWorld Crashon API archive as the sole source of round outcomes. Third-party repositories are research references, not alternate data sources.

## Reviewed projects

1. `kbuika/aviator-logger-predictor` — OCR/screen capture, round logging, CSV and model evaluation ideas. The repository metadata reports no recognized license and no LICENSE file was found. No source code is copied. Its desktop secondary-monitor OCR loop is not suitable for this Android/API-driven application.
2. `kakarla07/aviator-crash-analysis` — distribution, autocorrelation and chronological model evaluation research. No LICENSE file was found during review. No source code is copied. Its README reports near-zero lag autocorrelation and models failing on its own dataset; this is not evidence about GameOnWorld's separate Crashon implementation.
3. `side-quest-dev/aviator-verifier` — MIT-licensed SHA-512 provably-fair verifier. Its verifier source is already integrated in the Android app with attribution and a retained MIT notice. The implementation's algorithm cannot be assumed to match GameOnWorld until the operator documents the seed inputs and formula.
4. `Emretdeniz/Aviator-predictor` — OCR, Markov, LSTM/GRU, XGBoost and anomaly-detection ideas. No LICENSE file was found during review. No source code is copied. Desktop OCR and its model stack are not drop-in Android components.
5. `nocalc/Crash-Game-Prediction-Machine-Learning-Experiment-` — MIT-licensed OCR + RandomForest experiment. The MIT notice must accompany any copied substantial code. We have not copied its source; its RandomForest and OCR pipeline is not a drop-in Android implementation.
6. `TA-wiah/aviator_predictor` — Apache-2.0 licensed LSTM experiment. The reviewed source fetches history from hard-coded 1Win endpoints and uses TensorFlow/Keras plus Tkinter. It is not compatible with the GameOnWorld Crashon data source or the Android/Kotlin runtime. Its Apache license permits reuse subject to its notice and license conditions, but no source was copied because the runtime and data contracts do not match.
7. `ghostTLJ/aviator-predictor1` — MIT licensed and described as a Spin City Random Forest/Linear Regression predictor. The inspected `ml-service/app.py` does not run either model: it returns hard-coded prediction and confidence values. The README also identifies Spin City/WebSocket integration. It is not a usable model implementation for GameOnWorld, so no source was copied.
8. `dinethlive/crash-game-RAG` — its custom license explicitly limits use to personal, non-commercial purposes and excludes real-money betting. Its userscript targets Melbet game-frame WebSockets, stores browser-local vectors and calls Gemini. These restrictions and platform-specific dependencies make it unsuitable for integration into this Android project. No source was copied.

## Implemented in this branch

- The existing foreground-only Crashon API collector remains the only data source and continues storing unique round IDs locally.
- Existing Adaptive Learning, Forecast Intelligence, on-device ridge/EWMA research and Unified Forecast Engine remain in place. The Unified Forecast Engine evaluates candidates against their own chronological holdout baselines and requires at least a 3% improvement before selecting a candidate.
- Added a native Kotlin historical research suite: multiplier-band distribution, lag-1 autocorrelation, Markov band transitions and robust log-multiplier outlier diagnostics.
- Added native Kotlin random-forest regression research (8 shallow trees with bootstrap samples and randomized feature selection), evaluated with chronological calibration and untouched holdout stages.
- Added native gated recurrent sequence research for LSTM-style and GRU-style encoders with a fitted ridge readout, using the GameOnWorld chronological archive.
- Added native residual-boosted regression trees inspired by gradient boosting / XGBoost-style residual fitting. This is an independent compact Kotlin implementation, not the XGBoost library or copied source.
- Connected the recurrent and boosted-tree candidates to the Unified Forecast Engine alongside Random Forest.
- Added unit tests for minimum sample size, distributions, transitions, constant data, verifier availability safeguards and Random Forest baseline fallback.
- The dashboard explicitly states that provably-fair verification is unavailable until GameOnWorld documents/provides the relevant seed inputs and algorithm.
- No automated betting, stake sizing or bet execution is included.

## Performance evaluation status and limitations

- The current app already performs model evaluation; a separate third-party prediction package is not required to add basic evaluation.
- Forecast Intelligence fits ensemble weights on an earlier calibration segment, freezes those weights, and measures error on a later holdout segment.
- Unified Forecast Engine applies a per-candidate chronological holdout gate and retains the expanding-median baseline when no candidate passes.
- Candidate holdout windows are not identical across modules. The engine's cross-module improvement comparison is therefore a conservative selection heuristic, not a perfectly matched head-to-head benchmark. A future benchmark should run every candidate on the exact same chronological folds and report the same metrics.
- Historical distribution bands and their Wilson intervals describe past frequencies only. They are not probabilities for the next round.
- A meaningful real-world evaluation still requires a sufficiently large, timestamped GameOnWorld archive and continued prospective logging. Synthetic test data validates software behavior, not predictive performance.

## Not represented as complete

This branch does not include desktop OCR because the app already obtains official round outcomes directly from GameOnWorld's API; OCR would be a redundant, less reliable data path. The LSTM-style and GRU-style modules use fixed recurrent gates with a fitted ridge readout, not full backpropagation-through-time training or a third-party ML runtime. The gradient-boosted tree module is an independent compact Kotlin residual-boosting implementation, not the XGBoost library. Random Forest is also independently implemented. SHA-512 verification remains unavailable until GameOnWorld provides the seed inputs and confirms the exact algorithm. The five research modules do not create five independent prediction signals that can guarantee the next crash point.

All model candidates must be evaluated on GameOnWorld's own chronological archive, with no random train/test shuffle and no leakage. If a model does not outperform the existing baseline on an untouched later holdout, the baseline remains selected. Historical correlation, Markov transition rates, anomaly flags and diagnostic confidence are not probabilities of winning.
