#!/usr/bin/env bash
# Kombain: build mihomo (MetaCubeX/mihomo, the Clash Verge core) as an Android executable.
# app/executableSo/<abi>/libmihomo.so — a local SOCKS process for sing-box.
# The gVisor tag is not used: sing-box owns the TUN.
# arm64 is built with CGO off. android/arm and android/amd64 have no internal
# linker, so those two ABIs use the NDK clang.
set -euo pipefail
cd "$(dirname "$0")/../.."
MIHOMO_VERSION="${MIHOMO_VERSION:-v1.19.35}"
SRC="${MIHOMO_SRC:-$PWD/../mihomo}"
if [ -d "$SRC/.git" ]; then
  git -C "$SRC" fetch -q --depth 1 origin "refs/tags/$MIHOMO_VERSION:refs/tags/$MIHOMO_VERSION" 2>/dev/null || true
  git -C "$SRC" checkout -q -f "$MIHOMO_VERSION"
else
  git clone --depth 1 -b "$MIHOMO_VERSION" https://github.com/MetaCubeX/mihomo.git "$SRC"
fi
cd "$SRC"
LDFLAGS="-s -w -buildid= -X github.com/metacubex/mihomo/constant.Version=${MIHOMO_VERSION}"
# arm64 links internally with CGO off. Go still requires the NDK linker for
# android/arm and android/amd64 (there is no internal linker for those ABIs).
NDK_BIN=""
if [ -n "${ANDROID_NDK_HOME:-}" ] && [ -d "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin" ]; then
  NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
elif [ -d "$HOME/.local/lib/android/sdk/ndk/25.0.8775105/toolchains/llvm/prebuilt/linux-x86_64/bin" ]; then
  NDK_BIN="$HOME/.local/lib/android/sdk/ndk/25.0.8775105/toolchains/llvm/prebuilt/linux-x86_64/bin"
fi
build_one() { # goarch abi cgo cc
  local goarch=$1 abi=$2 cgo=$3 cc=$4
  mkdir -p "$ROOT/app/executableSo/$abi"
  local -a envargs=(GOTOOLCHAIN=auto CGO_ENABLED="$cgo" GOOS=android GOARCH="$goarch")
  if [ "$goarch" = "arm" ]; then envargs+=(GOARM=7); fi
  if [ -n "$cc" ]; then envargs+=(CC="$cc"); fi
  env "${envargs[@]}" go build -o "$ROOT/app/executableSo/$abi/libmihomo.so" \
    -trimpath -buildvcs=false -ldflags "$LDFLAGS" .
}
ROOT=$OLDPWD
build_one arm64 arm64-v8a 0 ""
if [ -z "$NDK_BIN" ]; then
  echo "NDK не найден: arm64 собран без CGO, armeabi-v7a и x86_64 требуют компоновщик NDK" >&2
  exit 1
fi
build_one amd64 x86_64 1 "$NDK_BIN/x86_64-linux-android21-clang"
build_one arm armeabi-v7a 1 "$NDK_BIN/armv7a-linux-androideabi21-clang"
