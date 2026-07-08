# On-demand voices (Play Asset Delivery)

The base app ships **Hindi** only. The other four voices (Gujarati, Kannada,
Marathi, Telugu) are **on-demand asset packs** downloaded the first time the user
taps a phrase in that language.

## Layout

| Module        | Delivery      | Contents                                   |
|---------------|---------------|--------------------------------------------|
| `:app`        | base install  | `assets/tts/hin/…` (bundled Hindi voice)   |
| `:voice_guj`  | on-demand     | `assets/tts/guj/…`                         |
| `:voice_kan`  | on-demand     | `assets/tts/kan/…`                         |
| `:voice_mar`  | on-demand     | `assets/tts/mar/…`                         |
| `:voice_tel`  | on-demand     | `assets/tts/tel/…`                         |

- Base install download drops from ~125 MB (all 5 voices) to **~40 MB** (Hindi +
  ONNX Runtime native libs). Each on-demand voice is a **~25 MB** download.
- Runtime wiring: `VoiceManager` (wraps `AssetPackManager`) exposes per-language
  `VoiceState` and `ensureAvailable()`. `MmsOnnxSynthesizer.speak()` calls
  `ensureAvailable()` first (downloads if needed); `warmUp()` never triggers a
  download. The UI (`TtsScreen`) renders download / progress / retry per card.

## Building

```bash
./gradlew :app:bundleRelease      # AAB with asset packs -> upload to Play
```

The AAB contains `base/` plus `voice_*/` packs. On-demand packs are **not** in a
plain `assembleDebug` APK, so `fetch()` does nothing when you install the APK
directly — you must test one of the two ways below.

## Testing on-demand downloads locally (no Play upload)

Play Asset Delivery needs the Play layer to serve packs. Use `bundletool`'s
local-testing mode, which stages packs on the device so `AssetPackManager` fetches
them from local storage:

```bash
# 1. Build the bundle
./gradlew :app:bundleRelease

# 2. Get bundletool (https://github.com/google/bundletool/releases)
#    Generate an APK set with local testing enabled
java -jar bundletool.jar build-apks \
    --bundle=app/build/outputs/bundle/release/app-release.aab \
    --output=app.apks \
    --local-testing \
    --ks=<your.keystore> --ks-key-alias=<alias>  # or --mode=default for a debug key flow

# 3. Install to a connected device (installs base + stages on-demand packs locally)
java -jar bundletool.jar install-apks --apks=app.apks
```

Then launch the app: Hindi works immediately; tapping a Gujarati/Kannada/
Marathi/Telugu phrase shows "Downloading…", then plays once the pack is staged.

## Testing via Play (closest to production)

Upload the AAB to an **internal testing** track in Play Console and install through
the Play Store on a test device. This exercises the real download path (including
metered-network prompts and `WAITING_FOR_WIFI`).

## Rollback

Voice models were quantized to INT8; the original fp32 `.ort` files are backed up
at `fp32_ort_backup/<code>.ort`. To revert a voice, copy the backup over the
corresponding `model.with_runtime_opt.ort`.
