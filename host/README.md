# motty-host

The host side of motty's agent notifications. It runs on your dev machine (macOS or Linux), next to Claude Code, Codex or OpenCode:

- `motty-host pair` adds this machine to the app with a QR code: no password, no copying keys (see [Pair with a QR code](#pair-with-a-qr-code)).
- `motty-host install` adds hooks to the agents' configs; `motty-host update` replaces the binary with a newer release (see [Update](#update)).
- When an agent inside tmux or herdr finishes or needs you, the hook stores a short event on the host and sends a **content-free wake signal** to your phone's UnifiedPush endpoint (ntfy).
- The motty app wakes up, connects to the host over SSH and asks `motty-host events --json` what happened. The notification opens the right host and tmux or herdr session.
- Chat View: the app reads a Claude Code session as messages and tool cards (`motty-host chat`) and types prompts, keys and approvals into its tmux or herdr pane (`send`, `keys`, `approve`), all over SSH. Photos and files from the composer arrive with `motty-host upload`.
- The app's inbox, Spaces and terminal sidebar list every tmux session, every herdr session with its workspaces, tabs and panes, and the agents in them with `motty-host sessions --json`; the inbox answers Claude Code's permission prompts with `motty-host answer` (see [Approvals from the phone](#approvals-from-the-phone)).

Agent output, prompts and paths never leave the host except over your own SSH connection. ntfy only sees that *something* happened, and when.

```
agent (tmux/herdr) hook ── motty-host ─┬─ events.jsonl / agent status (on the host)
                                       └─ POST "1" ──► ntfy ──► ntfy app (UnifiedPush) ──► motty
                                                                                           │
                         motty-host events --json  ◄──────────── SSH exec ─────────────────┘
```

## Why Go

One static binary per OS and CPU (`CGO_ENABLED=0`), no runtime to install, cross-compiled from any machine. The standard library covers everything the helper does: JSON merging that keeps your `settings.json` key order, HTTP for the signal, `flock` for concurrent hooks. Hooks start in a few milliseconds. A shell script would need `jq` and get JSON merging wrong in corner cases.

## Install

Download `motty-host-<os>-<arch>` (`linux` or `darwin`, `amd64` or `arm64`) from the latest stable release or the newest snapshot on the [releases page](https://github.com/fheinrich03/motty/releases); every push to `main` publishes a snapshot, every `v*` tag a stable release, each with `SHA256SUMS` next to the binaries. Later, `motty-host update` fetches newer ones itself:

```sh
mkdir -p ~/.local/bin
mv ~/Downloads/motty-host-darwin-arm64 ~/.local/bin/motty-host
chmod +x ~/.local/bin/motty-host
motty-host install
```

Or build it yourself (Go 1.26 or later): `cd host && CGO_ENABLED=0 go build -trimpath -o ~/.local/bin/motty-host .`

### Update

```sh
motty-host update            # the latest stable release
motty-host update --unstable # the newest build, snapshots of main included
motty-host update --select   # pick a stable release or snapshot in a fuzzy finder
motty-host update TAG        # e.g. snapshot-main-20261231-110853-de3ed94 or v0.2.0
motty-host update --check    # only show the installed and the newest versions
motty-host version           # the release tag this binary was built for (dev if built locally)
```

`update` downloads `motty-host-<os>-<arch>` of the release, checks it against the release's `SHA256SUMS`, keeps the running binary as `<path>.old` and renames the new one over it in one step, so the path stays the same and the installed hooks keep working while it runs. A symlink to the binary stays a symlink; the file it points to is replaced. Until the first `v*` tag there is no stable release, and plain `update` says so; use `--unstable` or `--select`. `--select` needs a terminal: it shows the newest 100 releases at once and loads older ones while it is open (Enter installs, Esc cancels). It never installs a release without `SHA256SUMS` (the snapshots before 2026-12-31). Run `motty-host install` after an update when the release notes say a version uses new hooks.

The GitHub API allows 60 requests an hour per network without an account; `GITHUB_TOKEN` or `GH_TOKEN`, if set, raises that.

`install` sets up every agent whose config directory exists (`~/.claude`, `$CODEX_HOME` or `~/.codex`, `~/.config/opencode`); pick some with `--agents claude,codex`. It prints what it changed. The hooks call the binary by its absolute path, so run `install` again after moving it.

To add the machine to motty, run `motty-host pair` and scan the code (next section). Then enable push: in motty tap **Push** on the host list, install the ntfy app if motty asks for it, and enable the host. motty registers a UnifiedPush endpoint for this host and runs `motty-host pair <endpoint>` over SSH. To pair by hand, copy the endpoint from the app and run `motty-host pair '<endpoint>'`.

Try the whole path without an agent: `motty-host test` (inside tmux, the notification opens that session).

### Pair with a QR code

```sh
motty-host pair
```

It shows a QR code; in motty open **Add host › Pair with a QR code** and scan it. motty creates its own SSH key, and `pair` asks before it allows that key:

```
Phone "motty on Pixel 9" wants to log in as me with the key
  SHA256:3jvR…
motty shows the same fingerprint. Accept? [y/N]
```

After `y` the host is saved in motty as a normal key login (push with content, reconnects, Mosh). Nothing else listens: the phone talks to your sshd.

How it works:

1. `pair` makes a throwaway Ed25519 key and adds it to `~/.ssh/authorized_keys` as
   `restrict,expiry-time="<now + 10 min>",command="<bin> pair-accept <id>" ssh-ed25519 … motty-host-pair:<id>:<expiry>`.
   sshd enforces all of it: no shell, pty or forwarding, only `pair-accept`, and not after the expiry time.
2. The QR code holds the address, port, user, the host key's type and fingerprint, and the throwaway private key (its 32-byte seed), as `motty://pair?…`.
3. motty logs in with the throwaway key and accepts only the host key from the code (no "unknown host key" question), then sends its own public key to `pair-accept`.
4. `pair-accept` removes the throwaway entry at once, so the code works only once, and waits for your answer at `pair`. On `y` it appends the phone's key (`ssh-ed25519 … <device>@motty`, no options); otherwise nothing.

Someone who photographs the code can at most ask; without your `y` they get nothing. Ctrl-C, a `n` or the expiry remove the throwaway entry; the next `pair` also cleans up entries left by a killed one. Only lines in exactly this format are ever removed; your own keys stay byte for byte. Edits go through a temp file and a rename and keep the file's mode; a missing `~/.ssh` is created with mode 0700.

The address: a Tailscale address (100.64.0.0/10) if the machine has one, else a private LAN address. The phone must reach it over SSH:

- same Wi-Fi: the LAN address works at home only;
- Tailscale on both devices: works from anywhere (recommended);
- a public address with the SSH port open;
- away from home with neither Tailscale nor an open port: not possible.

| Flag | Default |
| --- | --- |
| `--address ADDR` | Tailscale, else LAN address |
| `--port N` | 22 (the port sshd listens on, as the phone sees it) |
| `--user USER` | the current user |
| `--ttl 10m` | how long the code is valid (at most 1h) |
| `--host-key FILE` | `/etc/ssh/ssh_host_ed25519_key.pub`, else the ECDSA, else the RSA key |
| `--authorized-keys FILE` | `~/.ssh/authorized_keys` (change it if sshd's `AuthorizedKeysFile` points elsewhere) |
| `--name NAME` | this machine's name, as the host's name in motty |
| `--text` | also print the code as text, for **Paste code** in motty |

`motty-host` must sit at a path without spaces or quotes: sshd runs the forced command through your login shell. The pairing files are in `~/.local/state/motty-host/pairing/` (not `$XDG_STATE_HOME`, which sshd does not pass on).

`pair-accept` reads `{"public_key": "ssh-ed25519 …", "name": "…"}` on stdin and prints `{"version": 1, "ok": true, "host", "user", "fingerprint", "bin"}` or `{"version": 1, "ok": false, "error": "…"}`. It accepts only one Ed25519 key and writes the line itself, never the text it was sent.

### Where the signal goes (ntfy.sh or your own server)

The endpoint comes from the ntfy app: a URL like `https://ntfy.sh/upAbC123xyz?up=1` with a random topic that ntfy generates. To use your own ntfy server, set it as the default server in the ntfy app *before* enabling push in motty; the endpoint then points there and motty-host posts to it. motty-host has no server setting of its own: it posts to whatever endpoints the app paired.

Anyone who knows an endpoint URL can wake your phone (not read anything), so it is stored only in `~/.config/motty-host/config.json` with mode 0600, and shown shortened in output and logs.

### What install changes

| Agent | File | Change |
| --- | --- | --- |
| Claude Code | `~/.claude/settings.json` | Adds one hook group each to `hooks.Stop`, `hooks.Notification`, `hooks.UserPromptSubmit`, `hooks.PermissionRequest`, `hooks.SessionStart` and `hooks.SessionEnd`, command `<bin> hook claude`, timeout 10 s (`PermissionRequest`: 3660 s, see [Approvals](#approvals-from-the-phone)). Other keys, events and hooks stay, in their order. An invalid file is left alone. Run `install` again after updating motty-host to add hooks a newer version uses. |
| Codex | `$CODEX_HOME/config.toml` (default `~/.codex`) | Adds the top-level key `notify = ["<bin>", "hook", "codex"]` with a marker comment, before the first `[table]`. |
| OpenCode | `~/.config/opencode/plugins/motty-host.js` | A small server plugin (V2 API) that runs `<bin> hook opencode ...` on `session.status` idle (and the older `session.idle`) and on `permission.asked`. Restart OpenCode to load it. |

Before the first change to an existing file, a copy is saved next to it as `<file>.motty-backup`; later installs keep that first copy. Installing twice changes nothing. Symlinked config files stay symlinks.

Codex runs only one `notify` program. If yours already sets one, install leaves it and prints how to also call `motty-host hook codex "$JSON"` from your program (Codex passes the JSON as the last argument).

The OpenCode plugin follows the V2 plugin docs (`ctx.event.subscribe`) and event schemas of OpenCode 2.6.7; it has not been run against a live OpenCode yet. A file of the same name that motty-host did not write is never replaced.

`motty-host uninstall` removes exactly the entries above (only those whose command is motty-host's) and keeps paired phones; `motty-host unpair --all` forgets those.

## When it pushes

Only when the agent runs inside tmux or herdr, because the notification has to open a session. The tmux pane comes from `$TMUX_PANE` if the hook inherited it (Claude Code documents that hooks inherit its environment), else from the tmux pane whose shell is an ancestor of the hook process, else (OpenCode, whose server may run apart from the TUI) from a pane in the session's directory running `opencode`.

A herdr pane (herdr 0.9 or newer, checked against 0.9.5) is recognized by the variables herdr sets in every pane: `$HERDR_PANE_ID` names the pane, the session is the one whose socket is `$HERDR_SOCKET_PATH` (`herdr session list --json`, else `$HERDR_SESSION`, else `default`), and its current workspace and tab come from `herdr pane get`. If a pane has the variables of both (tmux started in a herdr pane or the other way round), the nearer of the two servers among the hook's ancestor processes decides.

| Agent event | Category | Agent status | Push |
| --- | --- | --- | --- |
| Claude `Stop` | `task_complete` | `done` | yes |
| Claude `Notification`, `permission_prompt` | `approval_required` | `waiting_approval` | yes |
| Claude `Notification`, `elicitation_dialog`, `elicitation_url_dialog`, `agent_needs_input` | `input_required` | `waiting_input` | yes |
| Claude `Notification`, `idle_prompt` and other types | – | – | no (the idle reminder repeats `Stop`) |
| Claude `UserPromptSubmit` | `task_started` | `working` | no |
| Claude `PermissionRequest` | `approval_pending` | `waiting_approval` | no (the `permission_prompt` Notification a few seconds later pushes, so a prompt answered at the desk stays quiet) |
| Claude `SessionStart` (not after a compaction) | `session_start` | `idle` | no |
| Claude `SessionEnd` | – | agent removed | no |
| Codex `agent-turn-complete` | `task_complete` | `done` | yes |
| OpenCode session idle | `task_complete` | `done` | yes |
| OpenCode `permission.asked` | `approval_required` | `waiting_approval` | yes |
| `motty-host test` | `test` | – | yes, even outside tmux (inside herdr it opens no pane) |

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
- `tmux`: where the agent runs; all fields empty for an agent in herdr and for a test event sent outside tmux.
- `herdr` (newer helpers only, for an agent in a herdr pane): `{ "session": "work", "workspace": "w1", "tab": "w1:t2", "pane": "w1:p3" }`, herdr's public ids. They are unique only within one herdr session.

### `motty-host sessions --json`

The tmux sessions a fresh `tmux attach` would see, then every running herdr session with its workspaces, tabs and panes, each with the agents last seen in its panes.

```json
{
  "version": 1,
  "host": "lagoon",
  "tmux": true,
  "herdr": true,
  "sessions": [
    {
      "name": "motty",
      "multiplexer": "tmux",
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
    },
    {
      "name": "work",
      "multiplexer": "herdr",
      "attached": false,
      "windows": 2,
      "workspaces": [
        {
          "id": "w1",
          "label": "site",
          "focused": true,
          "agent_status": "working",
          "tabs": [
            {
              "id": "w1:t1",
              "label": "1",
              "active": true,
              "agent_status": "working",
              "panes": [{ "id": "w1:p1", "focused": true, "label": "Fix the tests", "agent": "claude", "agent_status": "working", "cwd": "/Users/me/src/site" }]
            }
          ]
        },
        { "id": "w2", "label": "notes", "focused": false, "tabs": [ … ] }
      ],
      "agents": [
        { "agent": "claude", "status": "working", "workspace": "w1", "window": "w1:t1", "pane": "w1:p1", "updated": "2026-12-28T12:19:58Z" }
      ]
    }
  ]
}
```

- `multiplexer` (newer helpers; a reader treats a missing one as `tmux`): `tmux` or `herdr`.
- `tmux`: false if tmux is not installed; then there are no tmux sessions. There are none either if no tmux server runs.
- `herdr` (newer helpers): true if herdr is installed. Only running herdr sessions are listed; a herdr session has no `activity`, `attached` is always false and `windows` counts its workspaces. `workspaces` is herdr's tree from `workspace list`, `tab list` and `pane list`, in herdr's order: `focused` marks the workspace herdr shows, `active` the tab each workspace shows, a pane's `focused` the one pane with the focus in the whole session. `label` falls back to the id; a pane's `label` is its label or title, `agent` the agent herdr itself detects in it. A herdr agent's `workspace` is its workspace id, `window` its tab id and `pane` herdr's pane id, where the pane is now. A Claude Code that has no hook status (it started before the hooks were installed, or they never fired) is listed too when herdr reports a Claude Code session for its pane (`agent_session` in `pane list`, an id or the path of the session file; the pane's own `agent` may be missing, the session's counts) and that session's transcript exists: `status` follows herdr's (`working`, `blocked` as `waiting_input`, `done`, else `idle`), `updated` is the transcript's last change, `title` the pane's, `model` and `prompt` stay empty. A hook status for the pane always wins. tmux has no such signal, so a Claude Code in tmux needs the hooks.
- `status`: `working`, `waiting_approval`, `waiting_input`, `done` or `idle` (started, no task yet). One agent per pane (the latest); agents not heard from for 7 days are dropped.
- Optional, since helper 0.2: `title` (the pane title without the status glyph Claude Code puts in front; empty while it is tmux's default, the host name), `model` (as the agent reports it, e.g. `claude-opus-5-5`), `prompt` (the user's last prompt, 200 characters), `last_reply` (the agent's last answer, up to 4000 characters with line breaks kept) and `approval` while `status` is `waiting_approval`:

```json
"approval": { "id": "dnyhw8k14z08", "tool": "Bash", "detail": "make build", "answerable": true }
```

  `detail` is what the dialog shows: the command, file, URL or pattern, else the tool input as compact JSON. `answerable` is true while a hook waits for `motty-host answer`; otherwise the prompt can only be answered in the terminal (Codex has no approval hook, OpenCode's is not wired to an answer, and Claude Code installs from before 0.2 have no `PermissionRequest` hook).

### `motty-host chat (--pane ID | --tmux-session NAME | --herdr SESSION [--pane ID]) [--after CURSOR | --before CURSOR] [--limit N] [--thinking]`

Chat View for Claude Code: the session's transcript as normalized items. The agent is the newest Claude Code status recorded for the pane (or for any pane of the tmux session) whose pane still exists. With `--herdr` the pane is a pane of that herdr session (`w1:p3`); without `--pane` it is the Claude Code in the pane that has herdr's focus (what an attached client shows), else the newest one in the session. The transcript is the `transcript_path` the hooks report, or `<session id>.jsonl` under `$CLAUDE_CONFIG_DIR` or `~/.claude/projects/`. In herdr, a pane where herdr reports a Claude Code session but no hook ran counts as that agent too, with the session id or session file herdr gives. Claude Code's transcript format is not documented as stable; motty-host reads only top-level `user`, `assistant` and `system` lines (checked against Claude Code 2.1.352) and the `ai-title` and `permission-mode` lines.

Without a cursor it returns the last `--limit` items (default 200, cut at a line boundary, read from the last 8 MiB). `--after <cursor>` returns what was appended since; `--before <before>` the page before an earlier first page.

```json
{
  "version": 1,
  "host": "lagoon",
  "found": true,
  "agent": "claude",
  "agent_session": "0b7e2c1a-…",
  "tmux_session": "motty",
  "pane": "%3",
  "cwd": "/Users/me/src/motty",
  "project": "motty",
  "title": "Sign-in timeout",
  "model": "claude-opus-5-5",
  "branch": "main",
  "permission_mode": "default",
  "status": "waiting_approval",
  "status_message": "Claude needs your permission to use Bash",
  "updated": "2026-12-31T10:00:28Z",
  "pending": { "tool_use_id": "toolu_…", "name": "Bash", "target": "bun test auth", "detail": "Run tests" },
  "reset": false,
  "cursor": "0b7e2c1a-…:52311",
  "before": "0b7e2c1a-…:1022",
  "items": [
    { "id": "c821…#0", "kind": "user", "time": "2026-12-31T10:00:03Z", "text": "Add a timeout to the sign-in request." },
    { "id": "d081…#0", "kind": "tool_use", "tool_use_id": "toolu_…", "name": "Edit", "target": "src/sign-in.ts", "diff": ["-  return fetch(url)", "+  return fetch(url, …)"] },
    { "id": "2861…#0", "kind": "tool_result", "tool_use_id": "toolu_…", "summary": "+1 −1", "diff": [" export …", "-  return fetch(url)", "+  return fetch(url, …)", " }"] },
    { "id": "e45a…#0", "kind": "assistant", "text": "Done. The request now aborts after **10 s**." }
  ]
}
```

- `found`: false with a `reason` when no Claude Code session or transcript is known there; nothing else is set then.
- `tmux_session` and `pane`: where the agent runs now. For an agent in herdr (newer helpers) `tmux_session` is missing, `pane` is herdr's pane id and `herdr` says where it is: `{ "session": "work", "workspace": "w1", "tab": "w1:t2", "pane": "w1:p3" }`. `send`, `keys` and `approve` take that pane with `--herdr <session>`.
- `kind`: `user` (with `images`, the number of attached images), `assistant` (Markdown), `thinking` (only with `--thinking`), `tool_use`, `tool_result` or `marker` (`Conversation compacted`, `Interrupted`). Subagent lines, injected context, compact summaries and slash-command output are left out; a slash command shows as a `user` item like `/model opus`. Every prompt is its own `user` item, never merged: one per transcript entry, one per text block of an entry (`…#0`, `…#1`), and one per prompt typed while Claude was working (a `queued_command` attachment).
- `tool_use`: `name` is Claude Code's tool name; `target` is what it works on (command, path relative to `cwd`, pattern, URL, query, or the first string input of other tools), `detail` a description; `Edit`, `MultiEdit` and `Write` carry a `diff` built from the input, `TodoWrite` carries `todos` (`text`, `status`: `pending`, `in_progress`, `completed`).
- `tool_result`: follows its `tool_use`, often in a later page, with the same `tool_use_id`. `output` is the tool's text (first 80 lines, 4000 characters), `summary` a short result (`+3 −1`, `Read 64 lines`, `Wrote 12 lines`, `Found 3 files`, `Denied`, `Error`), `diff` the edit's real patch, `is_error` a failed call.
- `truncated`: the item's text, output or diff was cut.
- `pending`: the tool call waiting for permission: set while `status` is `waiting_approval` and the newest tool call has no result yet, else null.
- `cursor` and `before`: opaque. `reset` true means the cursor belonged to another session (for example after `/clear`) or the file was replaced: drop what you have and use this reply as a fresh first page.

### `motty-host send --pane ID [--herdr SESSION] [--no-enter] [--attach PATH]...`, `keys --pane ID [--herdr SESSION] KEY...`, `approve --pane ID [--herdr SESSION] (yes | no)`

They type into an agent's tmux pane on the default tmux server, or with `--herdr` into a pane of that herdr session (herdr 0.9 or newer, checked against 0.9.5), so they work while the terminal shows another pane or runs over Mosh.

- `send` reads the prompt from stdin (no quoting through the login shell, up to 256 KiB, no control characters). One line goes in with `send-keys -l`, several lines as one bracketed paste (`paste-buffer -p`); then, after 200 ms, Enter (Claude Code takes an Enter right after a paste as part of it).
- `send --attach PATH` (repeatable) pastes a file from `motty-host upload` in front of the text: each path as its own bracketed paste (tmux `paste-buffer -p`, herdr `pane.send_input`), even on one line, because Claude Code turns a *pasted* path to an image (`.png`, `.jpg`, `.jpeg`, `.gif`, `.webp`) into an `[Image #n]` chip and takes a typed one as plain text. Other files stay a path followed by a space, which Claude reads with its tools. The text may be empty when there is an attachment. Only paths inside the uploads folder are accepted (absolute, no `..`, the file must exist), so `send` cannot paste arbitrary file names. Checked against Claude Code 2.1.352 with a 3 MB JPEG, a small PNG and a text file in one call: two image blocks, the text intact, the `isMeta` companion line is not shown as a prompt. An old helper without the flag fails with `flag provided but not defined: -attach`.
- `keys` sends tmux key names, only these: `Escape`, `Enter`, `Tab`, `BTab` (Shift+Tab), `Space`, `BSpace`, the arrows, `C-c` and the digits 1 to 9.
- In herdr they talk to the session's API socket (the `socket_path` of `herdr session list --json`, one JSON line per request, like herdr's own CLI): one line with `pane.send_text`, several with `pane.send_input`, which herdr sends as a bracketed paste if the pane turned that on, keys with `pane.send_keys` under herdr's names (`esc`, `shift+tab`, `backspace`, `ctrl+c`, …). Not through the `herdr` command, which reads options like `--session` or `--help` anywhere in its arguments, prompts included. The screen for `approve` comes from `herdr pane read --source visible`.
- `approve` hands the decision to the agent's waiting `PermissionRequest` hook if there is one (like `answer`, see [Approvals](#approvals-from-the-phone)). Otherwise it reads the pane's screen and only acts if it shows Claude Code's permission prompt (numbered options with a `Yes` and a `No`): `yes` presses the number of the first `Yes` option, `no` presses Esc, which declines and lets you tell Claude what to do instead. Without such a prompt it fails with `no permission prompt on the pane's screen`. Checked against Claude Code 2.1.352.

### `motty-host upload --name NAME [--max-bytes N]`

Stores the file on stdin on the host and prints `{"version": 1, "path": "<absolute path>", "size": N}`. The app calls it as an exec channel over the SSH connection it already has and streams the file, so nothing else is opened.

- Path: `<cache>/motty/uploads/<YYYY-MM-DD>/<8 hex>/<name>` (`<cache>` = `$XDG_CACHE_HOME` or `~/.cache`); folders 0700, file 0600. Every upload gets its own folder, so equal names never collide and the file keeps a readable name.
- The name is reduced to one segment of `[A-Za-z0-9._-]` (anything else becomes `_`, leading dots go, at most 100 bytes with the extension kept, `file` if nothing is left): the path can be pasted into a prompt without quoting.
- Size limit `--max-bytes` (default and maximum the app uses: 50 MiB). One byte more fails with `file too large: the limit is 50 MiB`, and nothing stays behind; an empty file is refused too. The file is written as `<name>.part` and renamed when complete.
- Cleanup: every upload first removes upload folders (`<date>/<id>`) last changed more than 7 days ago and then empty date folders. It never follows symlinks and ignores what it cannot remove.

### `motty-host pair --json [--name NAME] ENDPOINT`

With an endpoint (any argument with `://` last), `pair` registers the app's push endpoint; without one it shows the QR code above.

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
  "herdr": false,
  "agents": { "claude": true, "codex": false, "opencode": false },
  "endpoints": ["https://ntfy.sh/upAbC…"]
}
```

### `motty-host answer [--json] REQUEST_ID (allow | deny)`, `focus (--pane ID | --herdr SESSION (--workspace ID | --tab ID | --pane ID)) [--json]`

```json
{ "version": 1, "ok": false, "error": "this request is no longer waiting: it was answered or it timed out; open the terminal" }
```

With `--json` a refusal is `ok: false` with a reason and exit status 0; only a wrong call exits non-zero.

- `answer` hands the decision to the hook waiting on the request (`approval.id` from `sessions`) and returns once the hook took it. It refuses a request that is no longer waiting.
- `focus` selects the pane's window and the pane, so attaching the session shows the agent. With `--herdr` it focuses a workspace, a tab (and its workspace) or a pane's tab, then the pane itself through `herdr agent focus` if herdr sees an agent in it (herdr's CLI focuses other panes only by direction). herdr moves every client attached to the session, the desktop's too, so the app uses it both before attaching and to switch inside an attached session.

### `close`, `kill`, `rename`, `new`: the Spaces menu

```
motty-host close (--pane PANE | --herdr SESSION (--workspace ID | --tab ID | --pane ID)) [--json]
motty-host kill (--tmux-session NAME | --herdr SESSION) [--json]
motty-host rename --name NEW (--tmux-session NAME | --herdr SESSION (--workspace ID | --tab ID | --pane ID)) [--json]
motty-host new (--tmux-session NAME | --herdr SESSION [--workspace ID]) [--name LABEL] [--json]
```

The app's three-dot menu in Spaces and the terminal sidebar runs these (helpers before them answer `unknown command`; the app then asks to run `motty-host update --unstable`). They print the same `ok`/`error` JSON as `answer`; `new` adds what it created:

```json
{ "version": 1, "ok": true, "workspace": "w3", "tab": "w3:t1", "pane": "w3:p1" }
```

- tmux (the default server, like `sessions`): `close --pane %3` is `kill-pane`, `kill` is `kill-session`, `rename` is `rename-session`, `new` is `new-window` (it becomes the session's current window; the answer has `window` as `session:index` and `pane`). Sessions are named with tmux's exact match (`-t =NAME`), never a prefix, so a stale list on the phone cannot hit another session. tmux session names cannot hold `:` or `.` (tmux would turn them into `_`).
- herdr (0.9 or newer, checked against 0.9.5) through the session's API socket like `send`, so names are free text (`--help` in a name stays a name): `workspace.close`, `tab.close`, `pane.close`, `workspace.rename`, `tab.rename`, `pane.rename`, `workspace.create` and, with `--workspace`, `tab.create`, always with `focus: false`; the app focuses what it opens. herdr closes a tab with its last pane and a workspace with its last tab. A workspace with linked worktree workspaces is refused by herdr (`workspace_group_close_required`); motty-host never closes the group. herdr sessions have no rename.
- `kill --herdr` runs `herdr session stop`, which ends every pane of the session; herdr keeps the session in its list as stopped. A session that is not running is refused, so a stale list cannot start one.
- Names are refused when empty, longer than 200 bytes, starting with `-`, or holding control characters.

### Approvals from the phone

Claude Code runs the `PermissionRequest` hook when it shows its permission dialog and keeps the dialog usable at the terminal while the hook runs. motty-host's hook stores the request and then waits, up to an hour (the hook's timeout is a minute longer, so Claude Code never has to stop it):

- `motty-host answer` drops a decision in the state dir; the hook prints it as `{"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": {"behavior": "allow"}}}` (or `deny` with a message) and Claude Code closes the dialog. Only *allow once* and *deny* are offered; *always allow* stays a terminal choice.
- Answered at the terminal: Claude Code goes on and ignores the hook's later output. The hook notices the dialog is gone (it reads the pane with `tmux capture-pane` or `herdr pane read`, but only to stop waiting, and only after it saw the dialog once) or a newer hook event, and lets go. Esc at the terminal stops the hook; the agent then shows as `waiting_input`.
- No answer within the hour: the hook ends without a decision and the dialog stays for the terminal.

Checked by hand with Claude Code 2.1.352 (allow and deny from `answer`, Yes and Esc at the terminal, `/exit`). CI runs the same path against a fake dialog in a real tmux pane, not against Claude Code. The dialog's keys are not documented; `approve` (above) is the fallback that types into it when no hook waits. That fallback answers whatever prompt is on the screen at that moment, which may be a newer one than the phone showed; the hook path is tied to one request id.

### The wake signal

`POST <endpoint>` with body `1` (`Content-Type: text/plain`). The body is a constant on purpose: UnifiedPush drops empty messages, and anything else would tell ntfy more than "something happened". The app does not read it; the instance the endpoint belongs to tells it which host to ask.

### Files

| Path | Content |
| --- | --- |
| `~/.config/motty-host/config.json` (`$XDG_CONFIG_HOME`) | `{"endpoints": [{"url", "name", "added"}]}`, mode 0600 |
| `~/.local/state/motty-host/events.jsonl` (`$XDG_STATE_HOME`) | One event per line, the last 200 |
| `~/.local/state/motty-host/agents/<agent>-<session>.json` | Latest status per agent session (with Claude Code's `transcript_path`) |
| `~/.local/state/motty-host/approvals/<id>.json`, `<id>.decision` | A waiting `PermissionRequest` hook and the decision handed to it |
| `~/.cache/motty/uploads/<date>/<id>/<name>` (`$XDG_CACHE_HOME`) | Photos and files uploaded from Chat View, removed after 7 days |
| `~/.local/state/motty-host/hook.log` | What hooks did, kept under 256 KB |
| `~/.local/state/motty-host/pairing/<id>.*` (always under `~`) | A running `pair`: its state, the phone's request, the answer; removed when it ends |

## Development

```sh
cd host
gofmt -l . && go vet ./... && go test ./...
```

The tests use a temporary `HOME` and never touch your real agent configs. The herdr tests run against a fake `herdr` script that answers with herdr 0.9.5's real output (`testdata/herdr`) and a fake API socket. `TestHerdrPaneForReal` starts its own herdr server in a temporary `HOME` (hook in a pane, `chat`, `send` into `cat`, every key, `approve`); it runs only with `MOTTY_REAL_HERDR=1`, which CI sets on Linux with herdr 0.9.5 installed. Three tests drive a real tmux server (skipped without tmux): two the default server (one of them answers a fake permission dialog with a waiting hook), one a private one under a temporary `TMUX_TMPDIR`. CI runs them on Linux and macOS and builds `motty-host-{linux,darwin}-{amd64,arm64}`, with the release tag as `main.version`, for the snapshot or stable release; the emulator tests install the Linux binary next to an sshd and fetch its events from the app.
