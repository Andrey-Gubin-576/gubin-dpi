#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$NDK" && -n "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ]]; then
  SDK="${ANDROID_HOME:-$ANDROID_SDK_ROOT}"
  NDK="$SDK/ndk/27.0.12077973"
fi
if [[ -z "$NDK" || ! -d "$NDK/toolchains/llvm/prebuilt" ]]; then
  echo "Set ANDROID_NDK_HOME (NDK 27.0.12077973) or ANDROID_HOME/ANDROID_SDK_ROOT." >&2
  exit 2
fi
HOST_TAG="linux-x86_64"
if [[ "$(uname -s)" == "Darwin" ]]; then HOST_TAG="darwin-x86_64"; fi
PREBUILT="$NDK/toolchains/llvm/prebuilt/$HOST_TAG"
if [[ ! -x "$PREBUILT/bin/aarch64-linux-android21-clang" ]]; then
  echo "NDK host toolchain not found at $PREBUILT" >&2
  exit 2
fi

export CC_aarch64_linux_android="$PREBUILT/bin/aarch64-linux-android21-clang"
export AR_aarch64_linux_android="$PREBUILT/bin/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$PREBUILT/bin/aarch64-linux-android21-clang"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-args=-Wl,-z,max-page-size=16384 -C link-args=-Wl,-z,common-page-size=16384"
export CC_armv7_linux_androideabi="$PREBUILT/bin/armv7a-linux-androideabi21-clang"
export AR_armv7_linux_androideabi="$PREBUILT/bin/llvm-ar"
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER="$PREBUILT/bin/armv7a-linux-androideabi21-clang"
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_RUSTFLAGS="-C link-args=-Wl,-z,max-page-size=16384 -C link-args=-Wl,-z,common-page-size=16384"

cd "$ROOT/rust"
for pair in 'aarch64-linux-android:arm64-v8a' 'armv7-linux-androideabi:armeabi-v7a'; do
  target="${pair%%:*}"
  abi="${pair##*:}"
  cargo build -p tg-ws-proxy-jni --lib --release --target "$target"
  install -D "target/$target/release/libtg_ws_proxy_jni.so" \
    "$ROOT/app/src/main/jniLibs/$abi/libtg_ws_proxy_jni.so"
done

echo "Telegram JNI libraries installed under app/src/main/jniLibs/"
