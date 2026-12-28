# motty

**motty** (*mobile tty*) is an open-source Android terminal for working with AI coding agents such as Claude Code, Codex and OpenCode from your phone.

Connect to your dev machine over SSH or Mosh, attach to your tmux sessions, and get a push notification when an agent finishes or needs your input.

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

Requirements: Android Studio, JDK 17+, Android SDK and NDK. Build instructions follow with the first app skeleton.

## Credits

- [mosh](https://mosh.org/) - the mobile shell
- [rjyo/mosh-android](https://github.com/rjyo/mosh-android) - prebuilt mosh libraries for the Android NDK
- [Termux](https://github.com/termux/termux-app) - terminal emulator and view libraries

## License

Not decided yet. Note that mosh is GPL-3.0, which applies to builds that link it.
