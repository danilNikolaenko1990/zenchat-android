#!/usr/bin/env bash
# Builds TDLib (the official open-source Telegram library) for arm64-v8a and copies it into the :tdlib module.
# Usage: scripts/build-tdlib.sh [work-dir]   (default: ../zenchat-tdlib; the td sources are cloned there)
# The TDLib commit is pinned in tdlib.commit. Works on macOS (Homebrew) and Linux (GitHub Actions, see
# .github/workflows/build.yml). Needs: cmake, php, gperf, perl, make, JDK 17, Android SDK (ANDROID_HOME).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${1:-$ROOT/../zenchat-tdlib}"
COMMIT="$(tr -d '[:space:]' < "$ROOT/tdlib.commit")"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
NDK_VERSION=23.2.8568313

if [ "$(uname)" = Darwin ]; then
  export JAVA_HOME="${JAVA_HOME_17:-${JAVA_HOME:-/Library/Java/JavaVirtualMachines/jdk-17.0.2.jdk/Contents/Home}}"
  for tool in php cmake gperf; do which "$tool" >/dev/null || brew install "$tool"; done
fi
export PATH="$JAVA_HOME/bin:$PATH"

mkdir -p "$WORK"
if [ ! -d "$WORK/td" ]; then
  git init -q "$WORK/td"
  git -C "$WORK/td" remote add origin https://github.com/tdlib/td.git
fi
if [ "$(git -C "$WORK/td" rev-parse HEAD 2>/dev/null || true)" != "$COMMIT" ]; then
  git -C "$WORK/td" fetch -q --depth 1 origin "$COMMIT"
  git -C "$WORK/td" checkout -q --force FETCH_HEAD
fi

SDKMANAGER="$SDK/cmdline-tools/latest/bin/sdkmanager"
# Licenses are accepted with `yes`; fed by process substitution, its "broken pipe" doesn't count as a failure.
"$SDKMANAGER" --install "ndk;$NDK_VERSION" "cmake;3.22.1" "build-tools;34.0.0" "platforms;android-34" >/dev/null < <(yes)

cd "$WORK/td/example/android"
[ -d third-party/openssl ] || ./build-openssl.sh "$SDK" "$NDK_VERSION"
./build-tdlib.sh "$SDK" "$NDK_VERSION" third-party/openssl c++_static Java 26 "arm64-v8a"

rm -rf "$ROOT/tdlib/src/main/java/org" "$ROOT/tdlib/src/main/jniLibs"
mkdir -p "$ROOT/tdlib/src/main/java" "$ROOT/tdlib/src/main/jniLibs"
cp -R tdlib/java/org "$ROOT/tdlib/src/main/java/"
cp -R tdlib/libs/arm64-v8a "$ROOT/tdlib/src/main/jniLibs/"
echo "TDLib $(git -C "$WORK/td" rev-parse --short HEAD) copied into tdlib/"
