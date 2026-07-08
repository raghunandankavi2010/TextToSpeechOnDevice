#!/usr/bin/env bash
#
# Build a reduced ONNX Runtime Android AAR (arm64, XNNPACK, only the ops the
# MMS-TTS int8 voices use) and drop it into app/libs/.
#
# Runs the whole toolchain inside Docker — the host needs only Docker, no NDK/cmake.
# Typical runtime: 30-60 min the first time (image build + ORT compile).
#
# Usage:
#   tools/reduced-ort/build-reduced-ort.sh
#
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
IMAGE="ort-reduced-android:1.27.0"
OUT_DIR="$REPO/app/libs"

echo ">> Building builder image ($IMAGE)…"
docker build -t "$IMAGE" "$HERE"

echo ">> Compiling reduced ONNX Runtime AAR (this is the long part)…"
# Mount the config + settings read-only at /work; write build output to a named volume
# inside the container, then copy the AAR out.
docker run --rm \
    -v "$HERE/reduced_ops.config:/work/reduced_ops.config:ro" \
    -v "$HERE/build_settings.json:/work/build_settings.json:ro" \
    -v "$OUT_DIR:/out" \
    "$IMAGE" \
    bash -c '
        set -euo pipefail
        python3 tools/ci_build/github/android/build_aar_package.py \
            --build_dir /build \
            --config MinSizeRel \
            --android_sdk_path "$ANDROID_SDK_ROOT" \
            --android_ndk_path "$ANDROID_NDK_HOME" \
            /work/build_settings.json
        # build_aar_package.py emits onnxruntime-android-<ver>.aar under aar_out/.
        aar=$(find /build/aar_out -name "onnxruntime-android-*.aar" | head -1)
        echo "built: $aar"
        mkdir -p /out
        cp "$aar" /out/onnxruntime-reduced.aar
    '

echo ">> Done. AAR at: $OUT_DIR/onnxruntime-reduced.aar"
ls -la "$OUT_DIR/onnxruntime-reduced.aar"
echo ">> Next: follow the 'Wiring the AAR' section in tools/reduced-ort/README.md"
