# motty

**motty** (*mobile tty*) is an open-source Android terminal for working with AI coding agents such as Claude Code, Codex and OpenCode from your phone.

Connect to your dev machine over SSH or Mosh, attach to your tmux or herdr sessions, and get a push notification when an agent finishes or needs your input.

motty is free and open source - no paid tiers.

> Status: early development. The first slice is implemented: a GPU-rendered terminal (libghostty-vt) over SSH or Mosh, with password or Ed25519 key login. CI tests it on an Android emulator; it has not been tried on a phone yet. Every push to `main` publishes a snapshot pre-release with the debug APK (`motty-debug.apk`) and the `motty-host` binaries, a `v*` tag a stable release with the same files: [releases](https://github.com/fheinrich03/motty/releases).

## Features

Working now:

- Terminal emulation by [libghostty-vt](https://github.com/ghostty-org/ghostty), drawn with OpenGL ES 3 from a glyph atlas
- SSH with password or key login, trust-on-first-use host key check
- Ed25519 keys generated on the device or imported, encrypted with a key from the Android Keystore; public key to copy or share
- Host list, soft keyboard input and an extra-keys row (Esc, Ctrl, Alt, Tab, arrows, Home/End, PgUp/PgDn)
- Mosh per host ("Use Mosh"): SSH starts `mosh-server`, then `mosh-client` takes over over UDP, so the session survives network switches and sleep. The host needs `mosh-server` and open UDP ports 60000-61000
- Session picker after login with a tab each for tmux and [herdr](https://herdr.dev) (tested with herdr 0.9.5): tmux sessions, or running herdr sessions with their workspaces. motty attaches the pick (herdr focuses the picked workspace first), re-attaches it after a dropped connection or an app kill, and opens it from `motty://connect?host=<id>&tmux=<session>` or `motty://connect?host=<id>&herdr=<session>[&workspace=<id>][&tab=<id>][&pane=<id>]`
- Spaces and the terminal sidebar list each key-login host's tmux sessions and herdr sessions, a herdr session as its tree of workspaces and tabs (panes where they hold an agent or split a tab) with herdr's focused workspace and active tab highlighted. A tap focuses that workspace, tab or pane in herdr over SSH (`motty-host focus --herdr`), which also switches the terminal when it shows that session already, and attaches it otherwise. Needs a `motty-host` with herdr support on the host

- Add a host with a QR code: `motty-host pair` on the computer shows a code with a one-time SSH key; motty scans it, pins the host key and hands over its own key, which the host adds after you confirm there. The phone must reach the host over SSH (same Wi-Fi, Tailscale on both devices, or an open SSH port)
- Updates from GitHub in Settings › Updates: the latest stable release, and with "Snapshots" on the three newest builds of `main` plus a fuzzy search (tag, date, commit) that loads older ones from GitHub when nothing loaded matches. Installing downloads the APK, checks it against the release's `SHA256SUMS` and hands it to Android's installer (motty asks once for "Install unknown apps"). Android does not install an older build over a newer one, so motty marks older builds and explains that going back needs an uninstall. No background checks, no account; GitHub allows 60 requests an hour per network
- Agent push: when Claude Code, Codex or OpenCode in tmux or herdr finishes or needs approval, the host helper [`motty-host`](host/README.md) sends a content-free wake signal through ntfy/UnifiedPush (no motty server, no FCM); motty fetches the details over SSH and the notification opens that tmux or herdr session. Set up per host on the Push screen; needs the ntfy app and, for details, a key login

Planned:

- Voice input for prompts

## Architecture

| Part | Choice |
| --- | --- |
| App | Kotlin + Jetpack Compose |
| Terminal emulator | [libghostty-vt](https://github.com/ghostty-org/ghostty) 1.1.0 (C API), built with Zig for Android and linked statically into a small JNI library |
| Renderer | OpenGL ES 3.0: cell backgrounds and instanced glyph quads from a glyph atlas |
| SSH | [sshj](https://github.com/hierynomus/sshj) with Bouncy Castle |
| Mosh | `mosh-client` (mosh 1.4.0) from [connectbot/mosh4android](https://github.com/connectbot/mosh4android), run as its own process in a PTY |
| Dictation | [tinyasr](https://github.com/dkaraush/tinyasr) (Rust, C API) on the phone, built with cargo for Android and linked statically into its own JNI library; the models are downloaded on first use, not bundled |
| Notifications | Agent hook → [`motty-host`](host/README.md) → ntfy wake-up signal → [UnifiedPush](https://unifiedpush.org) → motty; content over SSH |

The host side is `motty-host`, a small Go helper for macOS and Linux (`host/`): it installs agent hooks, keeps the latest agent events and lists tmux sessions with agent status. It needs no inbound ports beyond SSH/Mosh. See [host/README.md](host/README.md) for setup and its JSON formats.

## Development

Requirements:

- Android Studio (a version that supports Android Gradle Plugin 9.5), or JDK 17+ and the Android SDK with platform `android-37`
- Android NDK `29.0.14206865` and CMake 3.31.5 (Android Studio's SDK Manager installs both)
- [Zig](https://ziglang.org) 0.17.x, to build libghostty-vt
- [rustup](https://rustup.rs), to build tinyasr (the script installs the pinned Rust toolchain and both Android targets)

Build and run:

1. Build libghostty-vt once (and again when `native/build-libghostty-vt.sh` changes). It downloads the pinned source, checks its SHA-256 and builds `native/out/libghostty-vt/` for arm64-v8a and x86_64:

   ```sh
   ANDROID_NDK_HOME=/path/to/Android/sdk/ndk/29.0.14206865 native/build-libghostty-vt.sh
   ```

2. Fetch mosh-client (pinned release, SHA-256 checked) into `native/out/mosh/`:

   ```sh
   native/mosh/fetch-mosh-client.sh
   ```

3. Build tinyasr for dictation (pinned commit) into `native/out/tinyasr/`, again when `native/build-tinyasr.sh` changes:

   ```sh
   native/build-tinyasr.sh
   ```

4. Open the repository root in Android Studio and let Gradle sync, or create `local.properties` with `sdk.dir=/path/to/Android/sdk` when you build from the command line.
5. Build the debug APK and run lint:

   ```sh
   ./gradlew assembleDebug   # APK in app/build/outputs/apk/debug/
   ./gradlew lint            # report in app/build/reports/
   ```

6. Install on a connected device or emulator with `./gradlew installDebug`, or use Run in Android Studio.

Project layout:

| Path | Content |
| --- | --- |
| `app/` | The Android app (Kotlin, Jetpack Compose, Material 3), package `dev.motty` |
| `app/src/main/cpp/` | JNI bridges to libghostty-vt (`motty_jni.c`) and tinyasr (`asr_jni.c`), PTY for child processes (`pty.c`) and their CMake build |
| `app/src/main/java/dev/motty/terminal/` | Terminal session, transport interface, OpenGL renderer (`render/`) |
| `app/src/main/java/dev/motty/ssh/` | SSH connection, transport, keys, host key check |
| `app/src/main/java/dev/motty/mosh/` | mosh-server bootstrap over SSH, mosh-client in a PTY as a transport |
| `app/src/main/java/dev/motty/pair/` | Adding a host from the `motty-host pair` QR code |
| `app/src/main/java/dev/motty/push/` | Push screen, UnifiedPush receiver, background fetch of agent events over SSH, notifications |
| `app/src/main/java/dev/motty/voice/` | Dictation: model download with checksum check, recording, tinyasr engine |
| `app/src/main/java/dev/motty/update/` | Settings › Updates: GitHub releases, fuzzy search, APK download with checksum check, package installer |
| `host/` | `motty-host`, the host-side helper (Go): QR pairing, agent hooks, events, wake signal, self-update |
| `app/src/main/java/dev/motty/data/` | Hosts, keys and known hosts, stored in the app's private files |
| `app/src/androidTest/` | Instrumented tests: libghostty-vt bridge, rendered frames, key storage, SSH login, Mosh session, dictation with the real tinyasr models |
| `native/build-libghostty-vt.sh` | Builds the static libghostty-vt for Android |
| `native/mosh/fetch-mosh-client.sh` | Fetches the prebuilt mosh-client and its terminfo |
| `native/build-tinyasr.sh` | Builds the static tinyasr for Android |
| `gradle/libs.versions.toml` | Version catalog for all plugins and libraries |
| `.github/workflows/ci.yml` | CI: builds libghostty-vt and tinyasr (cached), runs `./gradlew lint testDebugUnitTest assembleDebug` (JVM unit tests in `app/src/test/`), builds `motty-host`, publishes both as a new snapshot pre-release on every push to `main` (a stable release for a `v*` tag), then runs the instrumented tests on an x86_64 emulator against a local sshd with mosh-server |

The app targets Android 8.0 (API 26) and up, and builds against API 37.

### Releases

CI gives every build one identity (job "Build identity" in `ci.yml`): the release tag, a `versionCode` equal to the workflow's run number, so each build installs over every earlier one, and a `versionName` the app and `motty-host` use to find themselves among the releases (a snapshot's tag, or a stable tag without its `v`). Local builds are `dev` with versionCode 1. The versionCode is also written into the release notes as `<!-- motty-version-code: N -->`, which the updater reads to tell older builds apart.

- Snapshot: every push to `main` publishes the pre-release `snapshot-main-<UTC time>-<sha>`, never marked latest.
- Stable: push a tag `v<major>.<minor>.<patch>` on a commit of `main`, e.g. `git tag v0.2.0 && git push origin v0.2.0`. CI builds it like a snapshot and publishes a release marked latest, with generated notes. The app's stable channel and `motty-host update` take GitHub's latest release.

All APKs are signed with the same key from the repository secrets (`MOTTY_SIGNING_*`), so stable and snapshot builds install over each other in both directions as long as the versionCode grows.

## Acknowledgements

- [Ghostty](https://github.com/ghostty-org/ghostty) - libghostty-vt terminal emulation (MIT). The library bundles third-party code listed in its `deps/libghostty-vt-third-party.json`, such as [simdutf](https://github.com/simdutf/simdutf) (Apache-2.0 or MIT) and [Highway](https://github.com/google/highway) (Apache-2.0 or BSD-3-Clause)
- [sshj](https://github.com/hierynomus/sshj) (Apache-2.0) and [Bouncy Castle](https://www.bouncycastle.org/) (MIT)
- [mosh](https://mosh.org/) (GPL-3.0-or-later) - the mobile shell, built for Android by [connectbot/mosh4android](https://github.com/connectbot/mosh4android), and [ConnectBot](https://github.com/connectbot/connectbot) for showing how to run it on Android

## License

motty is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See [LICENSE](LICENSE).

motty is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.

SPDX-License-Identifier: `GPL-3.0-or-later`
