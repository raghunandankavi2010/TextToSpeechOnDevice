# Self-contained image to build a reduced ONNX Runtime Android AAR.
# No NDK/cmake needed on the host — everything is installed here.
#
# Pinned to ONNX Runtime v1.27.0 so the produced runtime matches the .ort format
# version of the shipped voice models (they were converted with onnxruntime 1.27.0).
FROM ubuntu:22.04

ARG ORT_VERSION=v1.27.0
ARG NDK_VERSION=27.2.12479018
ARG CMDLINE_TOOLS=commandlinetools-linux-11076708_latest.zip

ENV DEBIAN_FRONTEND=noninteractive
ENV ANDROID_SDK_ROOT=/opt/android-sdk
ENV ANDROID_NDK_HOME=${ANDROID_SDK_ROOT}/ndk/${NDK_VERSION}

RUN apt-get update && apt-get install -y --no-install-recommends \
        openjdk-17-jdk git python3 python3-pip curl unzip ninja-build cmake ca-certificates \
    && rm -rf /var/lib/apt/lists/*

# Android cmdline-tools + NDK (no full Studio SDK needed).
RUN mkdir -p ${ANDROID_SDK_ROOT}/cmdline-tools \
    && curl -fsSL "https://dl.google.com/android/repository/${CMDLINE_TOOLS}" -o /tmp/cmdtools.zip \
    && unzip -q /tmp/cmdtools.zip -d ${ANDROID_SDK_ROOT}/cmdline-tools \
    && mv ${ANDROID_SDK_ROOT}/cmdline-tools/cmdline-tools ${ANDROID_SDK_ROOT}/cmdline-tools/latest \
    && yes | ${ANDROID_SDK_ROOT}/cmdline-tools/latest/bin/sdkmanager --licenses >/dev/null \
    && ${ANDROID_SDK_ROOT}/cmdline-tools/latest/bin/sdkmanager \
        "platform-tools" "platforms;android-34" "ndk;${NDK_VERSION}" >/dev/null

# ONNX Runtime source at the pinned tag (shallow, with submodules).
RUN git clone --depth 1 --branch ${ORT_VERSION} --recursive \
        https://github.com/microsoft/onnxruntime /onnxruntime

RUN pip3 install --no-cache-dir -r /onnxruntime/requirements.txt.in 2>/dev/null || true

WORKDIR /onnxruntime
