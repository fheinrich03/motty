#!/usr/bin/env bash
# Builds the static tinyasr library (on-device speech recognition for dictation) for the
# Android ABIs that motty ships.
#
# Needs rustup; installs the pinned Rust toolchain with both Android targets. Fetches the pinned
# tinyasr commit from GitHub. The models are not part of the build: the app downloads them
# (dev.motty.voice.AsrModels pins their Hugging Face revision and checksums).
#
# Output (gitignored), read by app/src/main/cpp/CMakeLists.txt:
#   native/out/tinyasr/include/tinyasr.h, tinylid.h
#   native/out/tinyasr/<abi>/libtinyasr.a
set -euo pipefail

# tinyasr_version() of this commit is 10; AsrModels pins models made for version 10.
COMMIT=caecfc07cc1ebc5cc13337642ae7641c56455a6d
REPO=https://github.com/dkaraush/tinyasr.git
# The crate is edition 2024 (Rust 1.85 or later).
RUST_TOOLCHAIN=1.101.0

# Keep in sync with ndk.abiFilters in app/build.gradle.kts.
ABIS=(arm64-v8a x86_64)

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
src="$root/native/build/tinyasr"
out="$root/native/out/tinyasr"

rust_target() {
  case "$1" in
    arm64-v8a) echo "aarch64-linux-android" ;;
    x86_64) echo "x86_64-linux-android" ;;
    *) echo "unsupported ABI: $1" >&2; exit 1 ;;
  esac
}

command -v rustup >/dev/null || { echo "rustup not found" >&2; exit 1; }
targets=()
for abi in "${ABIS[@]}"; do targets+=("$(rust_target "$abi")"); done
rustup toolchain install "$RUST_TOOLCHAIN" --profile minimal --target "$(IFS=,; echo "${targets[*]}")"

# A commit hash pins the source exactly; a shallow fetch of just that commit.
rm -rf "$src"
mkdir -p "$src"
git -C "$src" init -q
git -C "$src" remote add origin "$REPO"
git -C "$src" -c protocol.version=2 fetch -q --depth 1 origin "$COMMIT"
# Skip the models/ folder: it holds Git LFS files that the build does not need.
GIT_LFS_SKIP_SMUDGE=1 git -C "$src" checkout -q FETCH_HEAD
[ "$(git -C "$src" rev-parse HEAD)" = "$COMMIT" ] || { echo "fetched the wrong commit" >&2; exit 1; }

rm -rf "$out"
mkdir -p "$out/include"
for abi in "${ABIS[@]}"; do
  target="$(rust_target "$abi")"
  echo "building tinyasr $COMMIT for $abi ($target)"
  # A static library needs no linker; cargo runs none for this crate (no build script, no dependencies).
  (cd "$src" && cargo "+$RUST_TOOLCHAIN" build --release --features c-api --target "$target")
  mkdir -p "$out/$abi"
  cp "$src/target/$target/release/libtinyasr.a" "$out/$abi/libtinyasr.a"
done

cp "$src/include/tinyasr.h" "$src/include/tinylid.h" "$out/include/"
cp "$src/LICENSE" "$out/LICENSE"
echo "$COMMIT" > "$out/COMMIT"
ls -l "$out"/*/libtinyasr.a
echo "tinyasr ready in $out"
