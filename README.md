# SMH Signal Pro (Android)

Free crypto signal app with ads. Kotlin, Jetpack Compose, minSdk 26, targetSdk 36.

- `app/src/main/java/com/smhsignalpro/app/engine` is a line-by-line port of the browser engine (indicators, 19 patterns, 11-factor model, walk-forward backtest, Monte Carlo, risk, decision rules).
- `tools/mirror` holds the original engine (`engine.js`, `server.py`). `gen.js` and `cpi_gen.py` run it and write the fixtures in `app/src/test/resources`. `MirrorTest` and `CpiMirrorTest` require every Kotlin number to equal the original bit for bit.
- Ads (light): AdMob app open (fresh start, max once per 4 h) and 2 bottom banners, PG rating, with Unity Ads bidding through mediation. Debug builds use Google test ads; release builds use the real units. Consent through UMP.

## Build

CI (`.github/workflows/android.yml`) regenerates the fixtures, runs unit tests, lint, builds debug/release APKs and the release bundle, and runs UI tests on an emulator.

Release signing reads these repository secrets (never commit the keystore):
`SMH_KEYSTORE_BASE64`, `SMH_KEYSTORE_PASSWORD`, `SMH_KEY_ALIAS`, `SMH_KEY_PASSWORD`.
