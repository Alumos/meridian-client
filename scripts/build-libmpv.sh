#!/usr/bin/env bash
# Builds libmpv from the upstream sources, as LGPL, for the app's second playback engine. Run
# through `mise run libmpv`. Sources, tools and results stay in $MERIDIAN_CLIENT_CACHE/libmpv;
# app/build.gradle.kts packs what is in its jniLibs folder.
#
# Everything is linked into one libmpv.so. GPL parts of mpv and FFmpeg are off, and so is their
# networking: the app reads media itself and hands it over (native/mpv_jni.c).
set -euo pipefail

: "${ANDROID_HOME:?run through mise so ANDROID_HOME is set}"
: "${MERIDIAN_CLIENT_CACHE:?run through mise}"

ndk_version=30.0.16248370
api=26
root="$(cd "$(dirname "$0")/.." && pwd)"
base="$MERIDIAN_CLIENT_CACHE/libmpv"
cores="$(sysctl -n hw.ncpu 2>/dev/null || nproc)"
abis=("$@")
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a armeabi-v7a)

# name, repository, tag, commit
sources=(
  "dav1d https://github.com/videolan/dav1d.git 1.5.5 6c7bee685677fd997a431302be4fea8ea4017606"
  "freetype https://github.com/freetype/freetype.git VER-2-15-0 37515cf56ba3349656049edbed89ffc6f6466f2d"
  "fribidi https://github.com/fribidi/fribidi.git v1.0.18 15393e4937aa95bcf865d92143735746aeb654fa"
  "harfbuzz https://github.com/harfbuzz/harfbuzz.git 15.2.0 ed51d202cfd0c29372d3ee056eb0dc715688a410"
  "libass https://github.com/libass/libass.git 0.17.5 4a05d8127f525943ebf45fdc6497c9e665947f0d"
  "libplacebo https://github.com/haasn/libplacebo.git v7.387.0 275f7dea27924cdd34ab2e6c20e448b6bc4fab65"
  "ffmpeg https://github.com/FFmpeg/FFmpeg.git n9.1 74e4393595cf2b5857f0da925c4e0dd74ea306e5"
  "mpv https://github.com/mpv-player/mpv.git v0.42.0 b0841e8c4d156b8403dc1876c4cbd9011eb583f3"
)

ndk="$ANDROID_HOME/ndk/$ndk_version"
if [ ! -d "$ndk" ]; then
  "$ANDROID_HOME/cmdline-tools/latest/bin/android" --no-metrics sdk install "ndk;$ndk_version"
fi
bin="$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin)"

mkdir -p "$base/src"
if [ ! -x "$base/tools/bin/meson" ]; then
  python3 -m venv "$base/tools"
  "$base/tools/bin/pip" install -q --disable-pip-version-check -r "$root/scripts/libmpv-tools.txt"
fi
export PATH="$base/tools/bin:$PATH"

for entry in "${sources[@]}"; do
  read -r name url tag commit <<<"$entry"
  dir="$base/src/$name"
  if [ ! -d "$dir/.git" ]; then
    git -c advice.detachedHead=false clone -q --depth 1 --branch "$tag" "$url" "$dir"
  elif [ "$(git -C "$dir" rev-parse HEAD)" != "$commit" ]; then
    git -C "$dir" fetch -q --depth 1 origin tag "$tag"
    git -C "$dir" -c advice.detachedHead=false checkout -q "$tag"
  fi
  if [ "$(git -C "$dir" rev-parse HEAD)" != "$commit" ]; then
    echo "$name $tag 的提交号对不上" >&2
    exit 1
  fi
done
# FFmpeg waits for ever on a hardware decoder that has stopped working. With a time limit, mpv
# notices and decodes by itself.
git -C "$base/src/ffmpeg" checkout -q -- .
git -C "$base/src/ffmpeg" apply "$root/scripts/patches/ffmpeg-stuck-mediacodec.patch"
git -C "$base/src/libplacebo" submodule -q update --init --depth 1 \
  3rdparty/glad 3rdparty/jinja 3rdparty/markupsafe 3rdparty/fast_float

build() {
  local abi="$1" cc_triple family cpu
  case "$abi" in
    arm64-v8a) cc_triple=aarch64-linux-android family=aarch64 cpu=armv8-a ;;
    armeabi-v7a) cc_triple=armv7a-linux-androideabi family=arm cpu=armv7-a ;;
    *) echo "不支持的 ABI：$abi" >&2; exit 1 ;;
  esac
  # Named after the pinned sources and this script, so a change of either starts afresh.
  local stamp
  stamp="$(printf '%s\n' "${sources[@]}" | cat - "$0" "$root"/scripts/patches/*.patch | shasum -a 256 | cut -c1-12)"
  local work="$base/build/$stamp/$abi"
  local prefix="$work/prefix" cc="$bin/$cc_triple$api-clang"
  mkdir -p "$prefix"
  export PKG_CONFIG_LIBDIR="$prefix/lib/pkgconfig"

  cat > "$work/cross.txt" <<CROSS
[binaries]
c = '$cc'
cpp = '$cc++'
ar = '$bin/llvm-ar'
nm = '$bin/llvm-nm'
strip = '$bin/llvm-strip'
pkg-config = '$base/tools/bin/pkgconf'
[built-in options]
prefix = '$prefix'
libdir = 'lib'
buildtype = 'release'
default_library = 'static'
prefer_static = true
wrap_mode = 'nodownload'
b_staticpic = true
[host_machine]
system = 'android'
cpu_family = '$family'
cpu = '$cpu'
endian = 'little'
CROSS

  # Named outright, or Meson wraps the host's compiler in any compiler cache it comes across.
  printf "[binaries]\nc = '%s'\ncpp = '%s'\n" "$(command -v cc)" "$(command -v c++)" > "$work/native.txt"

  library() {
    local name="$1" log="$work/$1.log"
    shift
    [ ! -f "$work/$name.done" ] || return 0
    echo "== $abi $name"
    if ! { meson setup --reconfigure "$work/$name" "$base/src/$name" --cross-file "$work/cross.txt" \
      --native-file "$work/native.txt" "$@" \
      && ninja -C "$work/$name" -j "$cores" install; } > "$log" 2>&1; then
      tail -40 "$log" >&2
      exit 1
    fi
    touch "$work/$name.done"
  }

  library dav1d -Denable_tools=false -Denable_tests=false
  library freetype -Dbrotli=disabled -Dbzip2=disabled -Dpng=disabled -Dharfbuzz=disabled -Dzlib=disabled
  library fribidi -Dbin=false -Ddocs=false -Dtests=false
  library harfbuzz -Dauto_features=disabled -Dfreetype=enabled
  library libass -Dauto_features=disabled -Dasm=auto -Drequire-system-font-provider=false
  library libplacebo -Dauto_features=disabled -Dopengl=enabled -Ddovi=enabled -Ddemos=false -Dtests=false
  # Its C++ runtime has to be named for mpv, which is linked as C.
  if ! grep -q 'c++_static' "$prefix/lib/pkgconfig/libplacebo.pc"; then
    sed -i.bak '/^Libs:/ s/$/ -lc++_static -lc++abi/' "$prefix/lib/pkgconfig/libplacebo.pc"
  fi

  if [ ! -f "$work/ffmpeg.done" ]; then
    echo "== $abi ffmpeg"
    mkdir -p "$work/ffmpeg"
    if ! (
      cd "$work/ffmpeg"
      "$base/src/ffmpeg/configure" --prefix="$prefix" --target-os=android --enable-cross-compile \
        --arch="$family" --cpu="$cpu" --cc="$cc" --cxx="$cc++" --ar="$bin/llvm-ar" --nm="$bin/llvm-nm" \
        --ranlib="$bin/llvm-ranlib" --strip="$bin/llvm-strip" --pkg-config="$base/tools/bin/pkgconf" \
        --enable-static --disable-shared --enable-pic --enable-jni --enable-mediacodec --enable-libdav1d \
        --disable-programs --disable-doc --disable-debug --disable-network --disable-vulkan \
        --disable-avdevice --disable-encoders --disable-muxers --enable-muxer=spdif \
        && make -j "$cores" install
    ) > "$work/ffmpeg.log" 2>&1; then
      tail -40 "$work/ffmpeg.log" >&2
      exit 1
    fi
    grep -q '^#define CONFIG_GPL 0' "$work/ffmpeg/config.h"
    grep -q '^#define CONFIG_NONFREE 0' "$work/ffmpeg/config.h"
    touch "$work/ffmpeg.done"
  fi

  library mpv -Dgpl=false -Dlibmpv=true -Dcplayer=false -Dbuild-date=false -Dauto_features=disabled \
    -Ddefault_library=shared -Dgl=enabled -Degl-android=enabled -Dplain-gl=enabled \
    -Daudiotrack=enabled -Daaudio=enabled -Dandroid-media-ndk=enabled -Dzlib=enabled -Dvector=enabled \
    -Dlua=disabled -Dc_link_args=-Wl,--no-undefined

  local out="$base/jniLibs/$abi"
  mkdir -p "$out"
  "$bin/llvm-strip" --strip-unneeded -o "$out/libmpv.so" "$prefix/lib/libmpv.so"
  "$cc" -shared -fPIC -O2 -Wall -Wextra -Werror -I"$prefix/include" -o "$out/libmeridian_mpv.so" \
    "$root/native/mpv_jni.c" -L"$prefix/lib" -lmpv -Wl,-soname,libmeridian_mpv.so -Wl,--no-undefined -s
  # Nothing may be needed that Android does not have.
  "$bin/llvm-readelf" -d "$out/libmpv.so" | grep NEEDED
  if "$bin/llvm-readelf" -d "$out/libmpv.so" | grep -qE 'NEEDED.*(c\+\+_shared|avcodec|libass)'; then
    echo "libmpv.so 依赖了没有打包的库" >&2
    exit 1
  fi
  ls -l "$out"
}

for abi in "${abis[@]}"; do build "$abi"; done
echo "libmpv 已生成到 $base/jniLibs"
