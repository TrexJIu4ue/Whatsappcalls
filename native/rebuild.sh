#!/usr/bin/env bash
# Linux host, Android NDK r28c, CMake 3.22+ and Ninja on PATH.
set -euo pipefail
: "${ANDROID_NDK_ROOT:?Set ANDROID_NDK_ROOT to the installed r28c directory}"
src="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
out="$src/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$out"
(cd "$src/third_party/mobile" && sha256sum -c SHA256SUMS)
for engine in whisper llama; do
    mkdir "$work/$engine"
    tar -xzf "$src/third_party/mobile/$engine"-*.tar.gz -C "$work/$engine" --strip-components=1
    cmake -G Ninja -S "$src/native" -B "$work/build-$engine" -DCMAKE_BUILD_TYPE=Release \
        -DENGINE="$engine" -DENGINE_SOURCE="$work/$engine" \
        -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-34 -DANDROID_STL=c++_static \
        -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod
    cmake --build "$work/build-$engine" --target "pn_$engine" --parallel 4
    "$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
        -o "$out/libpn_$engine.so" "$work/build-$engine/libpn_$engine.so"
done
