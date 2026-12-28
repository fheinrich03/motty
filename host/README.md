# motty-host

The host side of motty's agent notifications. It runs on your dev machine (macOS or Linux), next to Claude Code, Codex or OpenCode:

- `motty-host install` adds hooks to the agents' configs.
- When an agent inside tmux finishes or needs you, the hook stores a short event on the host and sends a **content-free wake signal** to your phone's UnifiedPush endpoint (ntfy).
- The motty app wakes up, connects to the host over SSH and asks `motty-host events --json` what happened. The notification opens the right host and tmux session.

Agent output, prompts and paths never leave the host except over your own SSH connection. ntfy only sees that *something* happened, and when.

```
agent (in tmux) ── hook ── motty-host ─┬─ events.jsonl / agent status (on the host)
                                       └─ POST "1" ──► ntfy ──► ntfy app (UnifiedPush) ──► motty
                                                                                           │
                         motty-host events --json  ◄──────────── SSH exec ─────────────────┘
```

## Why Go

One static binary per OS and CPU (`CGO_ENABLED=0`), no runtime to install, cross-compiled from any machine. The standard library covers everything the helper does: JSON merging that keeps your `settings.json` key order, HTTP for the signal, `flock` for concurrent hooks. Hooks start in a few milliseconds. A shell script would need `jq` and get JSON merging wrong in corner cases.

## Install

Build it (Go 1.26 or later) or take `motty-host-<os>-<arch>` from the `motty-host` artifact of a CI run:

```sh
cd host
CGO_ENABLED=0 go build -trimpath -o ~/.local/bin/motty-host .
motty-host install
```

`install` sets up every agent whose config directory exists (`~/.claude`, `$CODEX_HOME` or `~/.codex`, `~/.config/opencode`); pick some with `--agents claude,codex`. It prints what it changed. The hooks call the binary by its absolute path, so run `install` again after moving it.

Then pair your phone: in motty open **Push** (bell icon on the host list), install the ntfy app if motty asks for it, and enable the host. motty registers a UnifiedPush endpoint for this host and runs `motty-host pair <endpoint>` over SSH. To pair by hand, copy the endpoint from the app and run `motty-host pair '<endpoint>'`.

Try the whole path without an agent: `motty-host test` (inside tmux, the notification opens that session).

### Where the signal goes (ntfy.sh or your own server)

The endpoint comes from the ntfy app: a URL like `https://ntfy.sh/upAbC123xyz?up=1` with a random topic that ntfy generates. To use your own ntfy server, set it as the default server in the ntfy app *before* enabling push in motty; the endpoint then points there and motty-host posts to it. motty-host has no server setting of its own: it posts to whatever endpoints the app paired.

Anyone who knows an endpoint URL can wake your phone (not read anything), so it is stored only in `~/.config/motty-host/config.json` with mode 0600, and shown shortened in output and logs.

### What install changes

| Agent | File | Change |
| --- | --- | --- |
| Claude Code | `~/.claude/settings.json` | Adds one hook group each to `hooks.Stop`, `hooks.Notification` and `hooks.UserPromptSubmit`, command `<bin> hook claude`, timeout 10 s. Other keys, events and hooks stay, in their order. An invalid file is left alone. |
| Codex | `$CODEX_HOME/config.toml` (default `~/.codex`) | Adds the top-level key `notify = ["<bin>", "hook", "codex"]` with a marker comment, before the first `[table]`. |
| OpenCode | `~/.config/opencode/plugins/motty-host.js` | A small server plugin (V2 API) that runs `<bin> hook opencode ...` on `session.status` idle (and the older `session.idle`) and on `permission.asked`. Restart OpenCode to load it. |

Before the first change to an existing file, a copy is saved next to it as `<file>.motty-backup`; later installs keep that first copy. Installing twice changes nothing. Symlinked config files stay symlinks.

Codex runs only one `notify` program. If yours already sets one, install leaves it and prints how to also call `motty-host hook codex "$JSON"` from your program (Codex passes the JSON as the last argument).

The OpenCode plugin follows the V2 plugin docs (`ctx.event.subscribe`) and event schemas of OpenCode 2.6.7; it has not been run against a live OpenCode yet. A file of the same name that motty-host did not write is never replaced.

`motty-host uninstall` removes exactly the entries above (only those whose command is motty-host's) and keeps paired phones; `motty-host unpair --all` forgets those.

## When it pushes

Only when the agent runs inside tmux, because the notification has to open a session. The pane comes from `$TMUX_PANE` (Claude Code and Codex pass their environment to hooks), else from the tmux pane whose shell is an ancestor of the hook, else (OpenCode, whose server may run apart from the TUI) from a pane in the session's directory running `opencode`.

| Agent event | Category | Agent status | Push |
| --- | --- | --- | --- |
| Claude `Stop` | `task_complete` | `done` | yes |
| Claude `Notification`, `permission_prompt` | `approval_required` | `waiting_approval` | yes |
| Claude `Notification`, `elicitation_dialog`, `elicitation_url_dialog`, `agent_needs_input` | `input_required` | `waiting_input` | yes |
| Claude `Notification`, `idle_prompt` and other types | – | – | no (the idle reminder repeats `Stop`) |
| Claude `UserPromptSubmit` | `task_started` | `working` | no |
| Codex `agent-turn-complete` | `task_complete` | `done` | yes |
| OpenCode session idle | `task_complete` | `done` | yes |
| OpenCode `permission.asked` | `approval_required` | `waiting_approval` | yes |
| `motty-host test` | `test` | – | yes, even outside tmux |

The same category for the same agent session and pane within 3 seconds counts once (OpenCode reports idle twice). Messages are cut to 200 characters with whitespace collapsed. A hook never prints anything and always exits 0, so it cannot block or slow an agent beyond the 5-second signal timeout; problems go to `~/.local/state/motty-host/hook.log`.

## JSON formats

Every document has `"version": 1`. Fields may be added in later versions; readers ignore unknown fields. Times are RFC 3339 in UTC.

### `motty-host events [--after ID] [--limit N]`

Stored events, oldest first; at most `--limit` (default 20) of the newest, only those with an ID above `--after`. The host keeps the last 200.

```json
{
  "version": 1,
  "host": "lagoon",
  "events": [
    {
      "id": "1798458000123456789",
      "time": "2026-12-28T12:20:00.123456789Z",
      "agent": "claude",
      "category": "task_complete",
      "agent_session": "5f0c…",
      "cwd": "/Users/me/src/motty",
      "project": "motty",
      "message": "All 42 tests pass. I updated the README.",
      "tmux": { "session": "motty", "window": "1", "pane": "%3" }
    }
  ]
}
```

- `id`: decimal string, strictly increasing (nanoseconds since 1970, bumped on collisions). Compare as a number.
- `agent`: `claude`, `codex`, `opencode` or `motty-host` (test events).
- `category`: `task_complete`, `approval_required`, `input_required` or `test`.
- `tmux`: where the agent runs; all fields empty for a test event sent outside tmux.

### `motty-host sessions --json`

The tmux sessions a fresh `tmux attach` would see, each with the agents last seen in its panes.

```json
{
  "version": 1,
  "host": "lagoon",
  "tmux": true,
  "sessions": [
    {
      "name": "motty",
      "attached": false,
      "windows": 3,
      "activity": "2026-12-28T12:20:00Z",
      "agents": [
        {
          "agent": "claude",
          "status": "waiting_approval",
          "category": "approval_required",
          "agent_session": "5f0c…",
          "window": "1",
          "pane": "%3",
          "cwd": "/Users/me/src/motty",
          "message": "Claude needs your permission to use Bash",
          "updated": "2026-12-28T12:19:58Z"
        }
      ]
    }
  ]
}
```

- `tmux`: false if tmux is not installed; `sessions` is then empty. It is also empty if no tmux server runs.
- `status`: `working`, `waiting_approval`, `waiting_input` or `done`. One agent per pane (the latest); agents not heard from for 7 days are dropped.

### `motty-host pair --json [--name NAME] ENDPOINT`

```json
{ "version": 1, "helper": "0.1.0", "bin": "/Users/me/.local/bin/motty-host", "added": true, "last_event": "1798458000123456789" }
```

`bin` is the helper's absolute path; the app calls it by that path later, because SSH exec shells often lack `~/.local/bin` in `PATH`. `last_event` is the newest event ID (empty if none), so the app shows only what happens after pairing.

### `motty-host status --json`

```json
{
  "version": 1,
  "helper": "0.1.0",
  "bin": "/Users/me/.local/bin/motty-host",
  "host": "lagoon",
  "tmux": true,
  "agents": { "claude": true, "codex": false, "opencode": false },
  "endpoints": ["https://ntfy.sh/upAbC…"]
}
```

### The wake signal

`POST <endpoint>` with body `1` (`Content-Type: text/plain`, `TTL: 86400`, `Urgency: high`). The body is a constant on purpose: UnifiedPush drops empty messages, and anything else would tell ntfy more than "something happened". The app does not read it; the instance the endpoint belongs to tells it which host to ask.

### Files

| Path | Content |
| --- | --- |
| `~/.config/motty-host/config.json` (`$XDG_CONFIG_HOME`) | `{"endpoints": [{"url", "name", "added"}]}`, mode 0600 |
| `~/.local/state/motty-host/events.jsonl` (`$XDG_STATE_HOME`) | One event per line, the last 200 |
| `~/.local/state/motty-host/agents/<agent>-<session>.json` | Latest status per agent session |
| `~/.local/state/motty-host/hook.log` | What hooks did, kept under 256 KB |

## Development

```sh
cd host
gofmt -l . && go vet ./... && go test ./...
```

The tests use a temporary `HOME` and never touch your real agent configs. One test drives a real tmux server (skipped without tmux). CI runs them on Linux and macOS and builds `motty-host-{linux,darwin}-{amd64,arm64}`; the emulator tests install the Linux binary next to an sshd and fetch its events from the app.
