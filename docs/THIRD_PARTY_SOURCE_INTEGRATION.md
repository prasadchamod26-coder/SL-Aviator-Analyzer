# Third-party source integrations

## Aviator Round Verifier

- Upstream: https://github.com/side-quest-dev/aviator-verifier
- Upstream file: `src/utils/verifier.ts`
- Upstream revision: `a79c8899c85be7fae0eb828cfde68da8aa35da08`
- License: MIT; full notice is in `app/src/main/assets/aviator-verifier/LICENSE-side-quest-dev.txt`.
- Integrated file: `app/src/main/assets/aviator-verifier/verifier.js`
- The seed concatenation, SHA-512 digest interpretation, 13-hex-digit extraction, normalization, and crash-point formula are retained from upstream.
- Adaptation: upstream uses CryptoJS; this Android WebView integration calls Android's standard Java SHA-512 implementation through a narrowly scoped JavaScript bridge.
- UI/runtime: local HTML/JavaScript is loaded in Android WebView; no external script CDN is used.

### Compatibility limitation

This is a completed-round verifier, not a future-round predictor. The current GameOnWorld Crashon public endpoint used by this app returns round IDs, crash points and timestamps, but does not provide the server/client seed inputs required by this verifier. Do not claim this verifies Crashon rounds unless the operator confirms the same provably-fair formula and supplies the required seeds.

## Predictor source review

The Apache-2.0 project `TA-wiah/aviator_predictor` contains a TensorFlow/Keras LSTM implementation, but it fetches 1Win endpoints and its dependencies include TensorFlow, pandas, NumPy and requests. Its fetch endpoints are not the app's GameOnWorld Crashon API. TensorFlow/Keras is not available as a normal Chaquopy Android Python wheel, so copying this script into the Android app would not create a runnable predictor. It is therefore not presented as an integrated working tool. Source reviewed: https://github.com/TA-wiah/aviator_predictor/blob/main/aviator_predictor.py

No third-party prediction output is described as a guaranteed result or betting signal.


## Build validation

The pull request runs the Android debug build and unit tests through `.github/workflows/android-ci.yml` before merge.
