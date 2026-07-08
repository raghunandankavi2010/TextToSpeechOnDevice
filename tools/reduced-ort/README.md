# Reduced ONNX Runtime build

Builds a custom ONNX Runtime Android library containing **only** the operators the
MMS-TTS int8 voices use, for **arm64 only**, with **XNNPACK** — trimming ~10–15 MB
off the native `.so` versus the full `com.microsoft.onnxruntime:onnxruntime-android`
AAR. Purely a size optimization; runtime behavior is unchanged.

## Why it's not built on the dev laptop

The dev machine has no NDK/cmake/Docker. This recipe runs the entire toolchain in a
container, so the **only host requirement is Docker**. Run it on CI or any Docker
host — not needed for day-to-day app development (the app builds fine against the
full Maven AAR until you swap in the reduced one).

## Files

| File | Purpose |
|------|---------|
| `reduced_ops.config`   | Op + type reduction list, generated from the shipped `.ort` voices. |
| `build_settings.json`  | ORT AAR build parameters (arm64, extended minimal, XNNPACK). |
| `Dockerfile`           | Self-contained builder (Ubuntu + JDK + Android cmdline-tools + NDK + ORT v1.27.0 source). |
| `build-reduced-ort.sh` | Builds the image, compiles the AAR, copies it to `app/libs/onnxruntime-reduced.aar`. |

ORT is pinned to **v1.27.0** to match the `.ort` format version of the shipped
models (converted with onnxruntime 1.27.0). Keep these in lockstep.

## Build

```bash
tools/reduced-ort/build-reduced-ort.sh    # needs Docker; ~30-60 min first run
# -> app/libs/onnxruntime-reduced.aar
```

## Wiring the AAR into the app

In `app/build.gradle.kts`, replace the Maven dependency with the local AAR:

```kotlin
dependencies {
    // ONNX Runtime — reduced custom build (arm64 + XNNPACK, MMS-TTS op set only).
    // implementation(libs.onnxruntime.android)   // <- remove the full Maven AAR
    implementation(files("libs/onnxruntime-reduced.aar"))
    ...
}
```

No Kotlin changes: the reduced AAR exposes the same `ai.onnxruntime.*` API, so
`MmsOnnxSynthesizer` is untouched. Rebuild and confirm:

```bash
./gradlew :app:assembleRelease
# then verify the app still synthesizes all 5 voices on a device,
# and check the APK's lib/arm64-v8a/libonnxruntime.so shrank.
```

## Verifying the size win

```bash
unzip -l app/build/outputs/apk/release/app-release.apk | grep libonnxruntime.so
```
Compare against a build using the full Maven AAR.

## Maintenance

If you add/remove a language or change the model architecture (re-export, different
quantization), **regenerate `reduced_ops.config`** from the new `.ort` files and
rebuild the AAR — otherwise inference will fail at runtime with a missing-operator
or missing-type error:

```bash
python -m onnxruntime.tools.convert_onnx_models_to_ort <dir-of-.ort-or-.onnx> \
    --optimization_style Runtime --enable_type_reduction --target_platform arm
# copy the produced required_operators_and_types.*.config over reduced_ops.config
```
