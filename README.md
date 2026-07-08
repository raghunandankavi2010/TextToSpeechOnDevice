# TextToSpeechOnDevice

Fully offline, on-device text-to-speech for Indian languages, using Meta's
**MMS-TTS** (VITS) voices run through **ONNX Runtime** with the **XNNPACK** execution
provider. No network or OS voice download is needed to synthesize speech.

## Voices

| Language | MMS code | Delivery |
|----------|----------|----------|
| Hindi | `hin` | bundled in base app |
| Gujarati | `guj` | on-demand pack (`:voice_guj`) |
| Kannada | `kan` | on-demand pack (`:voice_kan`) |
| Marathi | `mar` | on-demand pack (`:voice_mar`) |
| Telugu | `tel` | on-demand pack (`:voice_tel`) |

Voice models are **static INT8 (QDQ)** quantized (per-channel int8 weights + uint8
activations) for the XNNPACK int8 kernels — ~2× smaller and materially faster than
fp32, with negligible quality loss.

## Architecture

- `data/tts/MmsOnnxSynthesizer` — loads `.ort` voices, runs VITS inference, streams
  16 kHz PCM to `AudioTrack`; pipelines synthesis and playback per sentence.
- `data/tts/VoiceManager` — wraps Play `AssetPackManager`: per-language
  `VoiceState` (Ready / NotDownloaded / Downloading / Failed) and on-demand fetch.
- `data/tts/MmsVitsTokenizer` — reproduces the HF `VitsTokenizer` (drop unknowns,
  pad-interspersed ids).
- `presentation/` — Compose UI + `TtsViewModel`; cards show speak / download / progress.

## Size strategy

- **Base install ≈ 40 MB**: only Hindi + the ONNX Runtime native libs ship in the base
  app. The other four voices (~25 MB each) download on first use via Play Asset Delivery.
- Optional **reduced ONNX Runtime build** trims another ~10–15 MB off the native lib
  (arm64 + XNNPACK, MMS-TTS op set only).

## Docs

| Doc | What it covers |
|-----|----------------|
| [`docs/adding-a-voice.md`](docs/adding-a-voice.md) | **Add a new language** as an on-demand voice pack (quantize → pack module → wire Gradle → `Language` enum). |
| [`PLAY_ASSET_DELIVERY.md`](PLAY_ASSET_DELIVERY.md) | On-demand voice delivery: layout, building the AAB, testing downloads (`bundletool --local-testing` / internal track), rollback. |
| [`tools/reduced-ort/README.md`](tools/reduced-ort/README.md) | Building and wiring the size-reduced ONNX Runtime AAR. |

## CI

- [`.github/workflows/reduced-ort.yml`](.github/workflows/reduced-ort.yml) — builds
  the reduced ONNX Runtime AAR (Docker) and publishes it as an artifact; cached by
  recipe hash so unchanged inputs skip the long compile.

## Build

```bash
./gradlew :app:assembleDebug     # APK (on-demand packs excluded; Hindi works)
./gradlew :app:bundleRelease     # AAB with asset packs -> upload to Play
```
