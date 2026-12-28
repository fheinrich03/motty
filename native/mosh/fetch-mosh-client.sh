#!/usr/bin/env bash
# Fetches the prebuilt mosh-client (mosh 1.4.0, GPL-3.0-or-later) for the Android ABIs that motty
# ships, from the CI releases of https://github.com/connectbot/mosh4android, and checks every
# archive and embedded file against the SHA-256 values pinned below (the release's SHA256SUMS).
#
# The source of these binaries is that repository at tag $RELEASE (commit $COMMIT);
# android/build-android-release-assets.sh there builds them with the Android NDK.
#
# Output (gitignored), packaged by app/build.gradle.kts:
#   native/out/mosh/jniLibs/<abi>/libmosh-client.so   the executable, named like a library so that
#                                                     Android installs it into nativeLibraryDir,
#                                                     the only app directory it may exec from
#   native/out/mosh/assets/mosh/terminfo/x/xterm-256color
set -euo pipefail

RELEASE=android-2026.11.12
COMMIT=362e1b20080535c5b9ead23a209d4989734d1a9d
BASE_URL="https://github.com/connectbot/mosh4android/releases/download/$RELEASE"

# Keep in sync with ndk.abiFilters in app/build.gradle.kts.
ABIS=(arm64-v8a x86_64)

# Pinned from the release's SHA256SUMS: archive, mosh-client and terminfo.zip per ABI.
archive_sha256() {
  case "$1" in
    arm64-v8a) echo 3f2fa115aa88a905024d395400e974cc1830616df7acc7da0f9c796416d8941e ;;
    x86_64) echo a437bb90679152aa12855aceb2edae44f720a3d3692bac36cde87d140b638575 ;;
  esac
}
client_sha256() {
  case "$1" in
    arm64-v8a) echo 15812c04eb6e77158073286a70e69b07b4f331ccbe0d80076a31ca44974c37f5 ;;
    x86_64) echo 6745048ed35ac3f1faeb4b7835d0616b0734bb8a25cd9807bdf1dcc58bc78dc6 ;;
  esac
}
terminfo_sha256() {
  case "$1" in
    arm64-v8a) echo 8f4c870656391b17e60a359ec489c549535ab931995a150c2d516c6a58daf470 ;;
    x86_64) echo d5b75d96583554dab8f93e3a4045e79d9fa86a9d7f7751829be22862ae1dc858 ;;
  esac
}

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="$root/native/build/mosh"
out="$root/native/out/mosh"

sha256() {
  if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

check() {
  local file="$1" expected="$2" actual
  actual="$(sha256 "$file")"
  if [ "$actual" != "$expected" ]; then
    echo "checksum mismatch for $file: $actual" >&2
    exit 1
  fi
}

rm -rf "$out"
mkdir -p "$work" "$out/assets/mosh"
for abi in "${ABIS[@]}"; do
  archive="$work/mosh-android-$abi.zip"
  if [ ! -f "$archive" ] || [ "$(sha256 "$archive")" != "$(archive_sha256 "$abi")" ]; then
    curl -fsSL --retry 3 -o "$archive" "$BASE_URL/mosh-android-$abi.zip"
  fi
  check "$archive" "$(archive_sha256 "$abi")"

  rm -rf "$work/$abi"
  mkdir -p "$work/$abi" "$out/jniLibs/$abi"
  unzip -q "$archive" mosh-client terminfo.zip -d "$work/$abi"
  check "$work/$abi/mosh-client" "$(client_sha256 "$abi")"
  check "$work/$abi/terminfo.zip" "$(terminfo_sha256 "$abi")"

  install -m 755 "$work/$abi/mosh-client" "$out/jniLibs/$abi/libmosh-client.so"
  # The terminfo database is the same for every ABI; the app ships one copy as an asset.
  unzip -qo "$work/$abi/terminfo.zip" 'share/terminfo/*' -d "$work/$abi/terminfo"
  rm -rf "$out/assets/mosh/terminfo"
  cp -R "$work/$abi/terminfo/share/terminfo" "$out/assets/mosh/terminfo"
  echo "$abi: libmosh-client.so ($(client_sha256 "$abi"))"
done
find "$out" -type f | sort
