#!/usr/bin/env bash
# Builds the static libghostty-vt library for the Android ABIs that motty ships.
#
# Needs Zig 0.17.x and Android NDK 29 (ANDROID_NDK_HOME). Downloads the pinned
# libghostty-vt source and dependency tarballs, checks their SHA-256 and builds
# offline from them, as PACKAGING-LIBGHOSTTY.md in the source tarball describes.
#
# Output (gitignored), read by app/src/main/cpp/CMakeLists.txt:
#   native/out/libghostty-vt/include/ghostty/...
#   native/out/libghostty-vt/<abi>/libghostty-vt.a
set -euo pipefail

VERSION=1.1.0
SOURCE_SHA256=e6bc7f1299b57c74c61fbf8d8a05cc102974d0a848731dae568bb7a362eee570
DEPS_SHA256=a4165a3ad16193a0740eb77d1b1379d43cfd90f42d42a89bf74ce21794eb5ac8
BASE_URL="https://release.files.ghostty.org/libghostty-vt/$VERSION"

# Keep in sync with minSdk and ndk.abiFilters in app/build.gradle.kts.
ANDROID_API=26
ABIS=(arm64-v8a x86_64)

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
work="$root/native/build"
out="$root/native/out/libghostty-vt"

: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to an Android NDK 29 installation}"
command -v zig >/dev/null || { echo "zig not found (need 0.17.x)" >&2; exit 1; }
echo "zig $(zig version), NDK $ANDROID_NDK_HOME"

zig_target() {
  case "$1" in
    arm64-v8a) echo "aarch64-linux-android.$ANDROID_API" ;;
    x86_64) echo "x86_64-linux-android.$ANDROID_API" ;;
    *) echo "unsupported ABI: $1" >&2; exit 1 ;;
  esac
}

sha256() {
  if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

fetch() {
  local name="$1" expected="$2" file="$work/$1"
  if [ ! -f "$file" ] || [ "$(sha256 "$file")" != "$expected" ]; then
    curl -fsSL --retry 3 -o "$file" "$BASE_URL/$name"
  fi
  local actual
  actual="$(sha256 "$file")"
  if [ "$actual" != "$expected" ]; then
    echo "checksum mismatch for $name: $actual" >&2
    exit 1
  fi
}

mkdir -p "$work"
fetch "libghostty-vt-$VERSION.tar.gz" "$SOURCE_SHA256"
fetch "libghostty-vt-$VERSION-deps.tar.gz" "$DEPS_SHA256"

src="$work/libghostty-vt-$VERSION"
deps="$work/libghostty-vt-$VERSION-deps"
rm -rf "$src" "$deps"
tar -xzf "$work/libghostty-vt-$VERSION.tar.gz" -C "$work"
tar -xzf "$work/libghostty-vt-$VERSION-deps.tar.gz" -C "$work"

rm -rf "$out"
mkdir -p "$out"

for abi in "${ABIS[@]}"; do
  prefix="$work/install/$abi"
  rm -rf "$prefix"
  # --system needs a new, empty global cache (see PACKAGING-LIBGHOSTTY.md).
  cache="$(mktemp -d)"
  echo "building libghostty-vt $VERSION for $abi ($(zig_target "$abi"))"
  (
    cd "$src"
    ZIG_GLOBAL_CACHE_DIR="$cache" zig build \
      --prefix "$prefix" \
      --system "$deps" \
      -Doptimize=ReleaseFast \
      -Dcpu=baseline \
      -Dstrip=true \
      -Dtarget="$(zig_target "$abi")"
  )
  rm -rf "$cache"
  find "$prefix" -type f | sort

  archive="$prefix/lib/libghostty-vt.a"
  if [ ! -f "$archive" ]; then
    archive="$(find "$prefix/lib" -maxdepth 1 -name 'libghostty-vt*.a' | head -n 1)"
  fi
  [ -n "$archive" ] && [ -f "$archive" ] || { echo "no static library for $abi" >&2; exit 1; }
  mkdir -p "$out/$abi"
  cp "$archive" "$out/$abi/libghostty-vt.a"
  [ -d "$out/include" ] || cp -R "$prefix/include" "$out/include"
done

cp "$src/LICENSE" "$out/LICENSE"
echo "$VERSION" > "$out/VERSION"
echo "libghostty-vt $VERSION ready in $out"
