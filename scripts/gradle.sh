#!/usr/bin/env bash
# Runs a Gradle command inside the Android build container, e.g. `scripts/gradle.sh assembleDebug`.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
image="meridian-client-build:latest"

if ! docker image inspect "$image" > /dev/null 2>&1; then
  echo "构建镜像 $image 不存在，请先执行 mise run build-image" >&2
  exit 1
fi

tty_flag=()
[ -t 1 ] && tty_flag=(-t)

exec docker run --rm "${tty_flag[@]}" --platform linux/amd64 \
  -v "$root":/workspace \
  -v meridian-client-gradle:/root/.gradle \
  -w /workspace \
  "$image" ./gradlew --console=plain "$@"
