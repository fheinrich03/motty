# motty

**motty** (*mobile tty*) is an open-source Android terminal for working with AI coding agents such as Claude Code, Codex and OpenCode from your phone.

Connect to your dev machine over SSH or Mosh, attach to your tmux sessions, and get a push notification when an agent finishes or needs your input.

motty is free and open source - no paid tiers.

> Status: early development. Nothing to install yet.

## Planned features

- SSH terminal with key-based auth (keys in Android Keystore, unlocked with biometrics)
- Mosh support, so sessions survive network switches, sleep and bad connections
- tmux session picker
- Extra-keys bar (Esc, Ctrl, Tab, arrows) tuned for agent CLIs
- Push notifications when an agent is done or waiting, via a small host-side hook
- Voice input for prompts

## Architecture

| Part | Choice |
| --- | --- |
| App | Kotlin + Jetpack Compose |
| Terminal emulator | Termux terminal-emulator / terminal-view modules |
| SSH | sshj |
| Mosh | Native mosh client via the Android NDK (prebuilt static libraries from [rjyo/mosh-android](https://github.com/rjyo/mosh-android)) |
| Notifications | Host-side agent hook → ntfy (FCM later) |

The host side is a small helper on your dev machine (macOS or Linux): it installs agent hooks and lists tmux sessions. It needs no inbound ports beyond SSH/Mosh.

## Development

Requirements:

- Android Studio (a version that supports Android Gradle Plugin 9.5), or JDK 17+ and the Android SDK with platform `android-37`
- The NDK is not needed yet; it comes with Mosh support

Build and run:

1. Open the repository root in Android Studio and let Gradle sync, or create `local.properties` with `sdk.dir=/path/to/Android/sdk` when you build from the command line.
2. Build the debug APK and run lint:

   ```sh
   ./gradlew assembleDebug   # APK in app/build/outputs/apk/debug/
   ./gradlew lint            # report in app/build/reports/
   ```

3. Install on a connected device or emulator with `./gradlew installDebug`, or use Run in Android Studio.

Project layout:

| Path | Content |
| --- | --- |
| `app/` | The Android app (Kotlin, Jetpack Compose, Material 3), package `dev.motty` |
| `gradle/libs.versions.toml` | Version catalog for all plugins and libraries |
| `.github/workflows/ci.yml` | CI: `./gradlew lint assembleDebug` on every push to `main` and every pull request |

The app targets Android 8.0 (API 26) and up, and builds against API 37.

## Acknowledgements

- [mosh](https://mosh.org/) - the mobile shell
- [rjyo/mosh-android](https://github.com/rjyo/mosh-android) - prebuilt mosh libraries for the Android NDK
- [Termux](https://github.com/termux/termux-app) - terminal emulator and view libraries

## License

motty is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See [LICENSE](LICENSE).

motty is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.

SPDX-License-Identifier: `GPL-3.0-or-later`
