package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
)

// testHome points the helper at a temp home, so tests never touch the real agent configs.
func testHome(t *testing.T) string {
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("XDG_CONFIG_HOME", "")
	t.Setenv("XDG_STATE_HOME", "")
	t.Setenv("XDG_CACHE_HOME", "")
	t.Setenv("CODEX_HOME", "")
	t.Setenv("TMUX", "")
	t.Setenv("TMUX_PANE", "")
	// Tests may run inside a herdr pane; its variables would point hooks at the real herdr.
	for _, key := range []string{"HERDR_ENV", "HERDR_PANE_ID", "HERDR_TAB_ID", "HERDR_WORKSPACE_ID", "HERDR_SOCKET_PATH", "HERDR_SESSION", "HERDR_BIN_PATH"} {
		t.Setenv(key, "")
	}
	return home
}

func runCLI(t *testing.T, stdin string, args ...string) (string, int) {
	t.Helper()
	var out, errOut bytes.Buffer
	code := run(args, strings.NewReader(stdin), &out, &errOut)
	return out.String() + errOut.String(), code
}

func TestInstallStatusUninstall(t *testing.T) {
	home := testHome(t)
	claude := filepath.Join(home, ".claude", "settings.json")
	codex := filepath.Join(home, ".codex", "config.toml")
	plugin := filepath.Join(home, ".config", "opencode", "plugins", "motty-host.js")
	os.MkdirAll(filepath.Dir(claude), 0o755)
	os.MkdirAll(filepath.Dir(codex), 0o755)
	os.MkdirAll(filepath.Dir(plugin), 0o755)
	original := `{"model": "opus", "hooks": {"Stop": [{"hooks": [{"type": "command", "command": "say done"}]}]}}`
	os.WriteFile(claude, []byte(original), 0o600)
	codexOriginal := "model = \"o3\"\n\n[tui]\nnotifications = true\n"
	os.WriteFile(codex, []byte(codexOriginal), 0o644)

	out, code := runCLI(t, "", "install", "--bin", "/usr/local/bin/motty-host")
	if code != 0 {
		t.Fatalf("install failed (%d):\n%s", code, out)
	}
	settings, _ := os.ReadFile(claude)
	if !hasClaudeHooks(settings) || !strings.Contains(string(settings), "say done") {
		t.Fatalf("settings.json:\n%s", settings)
	}
	if info, _ := os.Stat(claude); info.Mode().Perm() != 0o600 {
		t.Errorf("settings.json mode changed to %v", info.Mode().Perm())
	}
	if backup, _ := os.ReadFile(claude + ".motty-backup"); string(backup) != original {
		t.Errorf("backup: %s", backup)
	}
	config, _ := os.ReadFile(codex)
	if !hasCodexNotify(string(config)) {
		t.Fatalf("config.toml:\n%s", config)
	}
	js, _ := os.ReadFile(plugin)
	if !isMottyPlugin(js) || !strings.Contains(string(js), `"/usr/local/bin/motty-host"`) {
		t.Fatalf("plugin:\n%s", js)
	}

	// A second install must not replace the backup taken before the first one.
	if out, code := runCLI(t, "", "install", "--bin", "/usr/local/bin/motty-host"); code != 0 || !strings.Contains(out, "already in") {
		t.Fatalf("reinstall (%d):\n%s", code, out)
	}
	if backup, _ := os.ReadFile(claude + ".motty-backup"); string(backup) != original {
		t.Errorf("backup replaced: %s", backup)
	}

	out, code = runCLI(t, "", "status", "--json")
	var status statusReport
	if code != 0 || json.Unmarshal([]byte(out), &status) != nil {
		t.Fatalf("status (%d):\n%s", code, out)
	}
	if !status.Agents["claude"] || !status.Agents["codex"] || !status.Agents["opencode"] || len(status.Endpoints) != 0 {
		t.Errorf("status: %+v", status)
	}

	if out, code := runCLI(t, "", "uninstall"); code != 0 {
		t.Fatalf("uninstall (%d):\n%s", code, out)
	}
	settings, _ = os.ReadFile(claude)
	if hasClaudeHooks(settings) || strings.Contains(string(settings), "motty-host") || !strings.Contains(string(settings), "say done") {
		t.Fatalf("settings.json after uninstall:\n%s", settings)
	}
	if config, _ := os.ReadFile(codex); string(config) != codexOriginal {
		t.Fatalf("config.toml after uninstall:\n%q", config)
	}
	if _, err := os.Stat(plugin); !os.IsNotExist(err) {
		t.Fatalf("plugin still there: %v", err)
	}
}

func TestInstallRefusesForeignFiles(t *testing.T) {
	home := testHome(t)
	plugin := filepath.Join(home, ".config", "opencode", "plugins", "motty-host.js")
	os.MkdirAll(filepath.Dir(plugin), 0o755)
	os.WriteFile(plugin, []byte("export default {}\n"), 0o644)
	codex := filepath.Join(home, ".codex", "config.toml")
	os.MkdirAll(filepath.Dir(codex), 0o755)
	os.WriteFile(codex, []byte("notify = [\"notify-send\"]\n"), 0o644)

	out, code := runCLI(t, "", "install", "--agents", "codex,opencode", "--bin", "/x/motty-host")
	if code == 0 {
		t.Fatalf("install succeeded over foreign files:\n%s", out)
	}
	if data, _ := os.ReadFile(plugin); string(data) != "export default {}\n" {
		t.Error("foreign plugin overwritten")
	}
	if data, _ := os.ReadFile(codex); string(data) != "notify = [\"notify-send\"]\n" {
		t.Error("foreign notify overwritten")
	}
	if !strings.Contains(out, "/x/motty-host hook codex") {
		t.Errorf("no manual steps for Codex:\n%s", out)
	}
}

func TestHookOutsideTmuxDoesNothing(t *testing.T) {
	home := testHome(t)
	out, code := runCLI(t, `{"hook_event_name":"Stop","session_id":"s"}`, "hook", "claude")
	if code != 0 || out != "" {
		t.Fatalf("hook printed %q, exit %d", out, code)
	}
	events, _ := os.ReadFile(filepath.Join(home, ".local", "state", "motty-host", "events.jsonl"))
	if len(events) != 0 {
		t.Fatalf("event stored outside tmux: %s", events)
	}
	if out, code := runCLI(t, "garbage", "hook", "nonsense", "x"); code != 0 || out != "" {
		t.Fatalf("bad hook call printed %q, exit %d", out, code)
	}
}

// TestHookInTmuxSignalsAndListsSession runs the whole host path against a real tmux server:
// hook -> event with the tmux session -> wake signal -> events and sessions JSON.
func TestHookInTmuxSignalsAndListsSession(t *testing.T) {
	tmux, err := exec.LookPath("tmux")
	if err != nil {
		t.Skip("tmux not installed")
	}
	testHome(t)
	session := fmt.Sprintf("motty-host-test-%d", os.Getpid())
	if out, err := exec.Command(tmux, "new-session", "-d", "-s", session, "-x", "80", "-y", "24").CombinedOutput(); err != nil {
		t.Fatalf("tmux new-session: %v %s", err, out)
	}
	defer exec.Command(tmux, "kill-session", "-t", session).Run()
	info, err := exec.Command(tmux, "display-message", "-p", "-t", session, "#{socket_path}\t#{pane_id}").Output()
	if err != nil {
		t.Fatal(err)
	}
	socket, paneID, _ := strings.Cut(strings.TrimSpace(string(info)), "\t")
	t.Setenv("TMUX", socket+",1,0")
	t.Setenv("TMUX_PANE", paneID)

	var signals atomic.Int32
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		if string(body) == signalBody {
			signals.Add(1)
		}
	}))
	defer server.Close()
	if out, code := runCLI(t, "", "pair", "--name", "test", server.URL+"/upTest"); code != 0 {
		t.Fatalf("pair (%d): %s", code, out)
	}

	stop := `{"session_id":"claude-1","cwd":"/src/motty","hook_event_name":"Stop","last_assistant_message":"Refactor finished."}`
	if out, code := runCLI(t, stop, "hook", "claude"); code != 0 || out != "" {
		t.Fatalf("hook printed %q, exit %d", out, code)
	}
	if signals.Load() != 1 {
		t.Fatalf("got %d signals, want 1", signals.Load())
	}

	out, _ := runCLI(t, "", "events", "--json")
	var events eventsReport
	if err := json.Unmarshal([]byte(out), &events); err != nil || len(events.Events) != 1 {
		t.Fatalf("events: %v\n%s", err, out)
	}
	ev := events.Events[0]
	if ev.Agent != "claude" || ev.Category != categoryTaskComplete || ev.Tmux.Session != session || ev.Tmux.Pane != paneID || ev.Message != "Refactor finished." {
		t.Fatalf("event: %+v", ev)
	}

	out, _ = runCLI(t, "", "sessions", "--json")
	var sessions sessionsReport
	if err := json.Unmarshal([]byte(out), &sessions); err != nil || !sessions.Tmux {
		t.Fatalf("sessions: %v\n%s", err, out)
	}
	found := false
	for _, s := range sessions.Sessions {
		if s.Name == session {
			found = len(s.Agents) == 1 && s.Agents[0].Status == statusDone && s.Agents[0].Agent == "claude"
		}
	}
	if !found {
		t.Fatalf("session %s with a done claude agent missing:\n%s", session, out)
	}

	// The next prompt marks the agent as working without waking the phone.
	runCLI(t, `{"session_id":"claude-1","hook_event_name":"UserPromptSubmit","prompt":"next"}`, "hook", "claude")
	if signals.Load() != 1 {
		t.Fatalf("prompt sent a signal")
	}
	out, _ = runCLI(t, "", "sessions", "--json")
	if !strings.Contains(out, `"status": "working"`) {
		t.Fatalf("agent not working:\n%s", out)
	}
}
