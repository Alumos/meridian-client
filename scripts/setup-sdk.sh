#!/usr/bin/env bash
# Installs the Android SDK into $ANDROID_HOME (set by mise.toml). Run through `mise run setup-sdk`.
# Accepts the Android SDK license.
set -euo pipefail

: "${ANDROID_HOME:?run through mise so ANDROID_HOME is set}"
: "${MERIDIAN_CLIENT_CACHE:?run through mise}"

case "$(uname -s)-$(uname -m)" in
  Darwin-arm64)
    zip=commandlinetools-mac_arm64-17093898_latest.zip
    sha1=5b48dd166df0f8c1fd468a2420f1b763df069a9c ;;
  Darwin-x86_64)
    zip=commandlinetools-mac_x86_64-17093898_latest.zip
    sha1=cb496b3939f2e07eb999cf766d5201641c485d2f ;;
  Linux-x86_64)
    zip=commandlinetools-linux-17093898_latest.zip
    sha1=004febf4fc1c08a429c3a8bb9811ce5b48c69652 ;;
  *)
    echo "本脚本只支持 macOS 和 x86_64 的 Linux" >&2
    exit 1 ;;
esac

tools="$ANDROID_HOME/cmdline-tools/latest"
if [ ! -x "$tools/bin/sdkmanager" ]; then
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  curl -fsSLo "$tmp/tools.zip" "https://dl.google.com/android/repository/$zip"
  echo "$sha1  $tmp/tools.zip" | shasum -a 1 -c -
  unzip -q "$tmp/tools.zip" -d "$tmp"
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  mv "$tmp/cmdline-tools" "$tools"
fi

# cmdline-tools 24 replaced sdkmanager with `android sdk`, which needs no separate license step.
# `--no-metrics` turns off its usage reporting.
"$tools/bin/android" --no-metrics sdk install \
  "platform-tools" \
  "platforms;android-36" \
  "platforms;android-37.1" \
  "build-tools;36.0.0"

echo "Android SDK 已安装到 $ANDROID_HOME"
