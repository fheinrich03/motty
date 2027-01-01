package main

import (
	"bufio"
	"encoding/json"
	"net"
	"os"
	"os/exec"
	"path/filepath"
	"reflect"
	"strings"
	"sync"
	"syscall"
	"testing"
	"time"
)

// writeHerdrClaudeStatus stores what the hooks would record for a Claude Code session in a herdr
// pane; updated orders statuses (newest first).
func writeHerdrClaudeStatus(t *testing.T, home, session string, place Herdr, status, transcript string, updated time.Time) {
	t.Helper()
	st := AgentStatus{
		Agent: "claude", AgentSession: session, Status: status, Category: "x", Cwd: "/home/dev/motty",
		Updated: updated.UTC().Format(time.RFC3339Nano), Herdr: &place, TranscriptPath: transcript,
	}
	data, _ := json.Marshal(st)
	dir := filepath.Join(home, ".local", "state", "motty-host", "agents")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(dir, "claude-"+session+".json"), data, 0o600); err != nil {
		t.Fatal(err)
	}
}

// shortTempDir is a fresh directory under /tmp: unix socket paths must stay under 104 bytes, more
// than macOS's t.TempDir() leaves.
func shortTempDir(t *testing.T) string {
	t.Helper()
	dir, err := os.MkdirTemp("/tmp", "mh")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { os.RemoveAll(dir) })
	return dir
}

// fakeHerdrSocket stands in for a herdr session's API socket: it records every request and
// answers ok, pane_not_found for pane w9:p9, workspace_not_found for workspace w9, and new ids
// for workspace.create and tab.create. Its socket goes into the session list the fake
// herdr prints, for the session "work".
func fakeHerdrSocket(t *testing.T) func() []map[string]any {
	t.Helper()
	dir := shortTempDir(t)
	socket := filepath.Join(dir, "herdr.sock")
	listener, err := net.Listen("unix", socket)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { listener.Close() })
	var mu sync.Mutex
	var requests []map[string]any
	go func() {
		for {
			conn, err := listener.Accept()
			if err != nil {
				return
			}
			line, _ := bufio.NewReader(conn).ReadBytes('\n')
			var request map[string]any
			json.Unmarshal(line, &request)
			mu.Lock()
			requests = append(requests, request)
			mu.Unlock()
			params, _ := request["params"].(map[string]any)
			switch {
			case params["pane_id"] == "w9:p9":
				conn.Write([]byte(`{"id":"x","error":{"code":"pane_not_found","message":"pane w9:p9 not found"}}` + "\n"))
			case params["workspace_id"] == "w9":
				conn.Write([]byte(`{"id":"x","error":{"code":"workspace_not_found","message":"workspace w9 not found"}}` + "\n"))
			case request["method"] == "workspace.create":
				conn.Write([]byte(`{"id":"x","result":{"type":"workspace_created","workspace":{"workspace_id":"w3"},"tab":{"tab_id":"w3:t1","workspace_id":"w3"},"root_pane":{"pane_id":"w3:p1"}}}` + "\n"))
			case request["method"] == "tab.create":
				conn.Write([]byte(`{"id":"x","result":{"type":"tab_created","tab":{"tab_id":"w1:t3","workspace_id":"w1"},"root_pane":{"pane_id":"w1:p5"}}}` + "\n"))
			default:
				conn.Write([]byte(`{"id":"x","result":{"type":"ok"}}` + "\n"))
			}
			conn.Close()
		}
	}()
	list := `{"sessions":[{"name":"default","running":false,"socket_path":"/nowhere/herdr.sock"},{"name":"work","running":true,"socket_path":"` + socket + `"}]}`
	sessions := filepath.Join(dir, "session-list.json")
	if err := os.WriteFile(sessions, []byte(list), 0o600); err != nil {
		t.Fatal(err)
	}
	t.Setenv("HERDR_FAKE_SESSIONS", sessions)
	return func() []map[string]any {
		mu.Lock()
		defer mu.Unlock()
		return append([]map[string]any(nil), requests...)
	}
}

func TestChatInHerdr(t *testing.T) {
	home := testHome(t)
	noTmuxServer(t)
	fakeHerdr(t)
	t.Setenv("CLAUDE_CONFIG_DIR", "")
	transcript, _ := filepath.Abs(fixture)
	now := time.Now()
	// w1:p2 is the newest; w2:p2 has herdr's focus (pane-list.json); w1:p9 is gone.
	writeHerdrClaudeStatus(t, home, "s-newest", Herdr{Session: "work", Workspace: "w1", Tab: "w1:t1", Pane: "w1:p2"}, statusDone, transcript, now)
	writeHerdrClaudeStatus(t, home, "s-focused", Herdr{Session: "work", Workspace: "w2", Tab: "w2:t2", Pane: "w2:p2"}, statusWaitingApproval, transcript, now.Add(-time.Minute))
	writeHerdrClaudeStatus(t, home, "s-gone", Herdr{Session: "work", Workspace: "w1", Tab: "w1:t1", Pane: "w1:p9"}, statusDone, transcript, now.Add(time.Minute))

	chat := func(args ...string) chatReport {
		t.Helper()
		out, code := runCLI(t, "", append([]string{"chat"}, args...)...)
		var report chatReport
		if code != 0 || json.Unmarshal([]byte(out), &report) != nil {
			t.Fatalf("chat %v: exit %d\n%s", args, code, out)
		}
		return report
	}
	// Without a pane: the Claude Code an attached client shows.
	focused := chat("--herdr", "work")
	if !focused.Found || focused.AgentSession != "s-focused" || focused.Pane != "w2:p2" || focused.TmuxSession != "" ||
		focused.Herdr == nil || *focused.Herdr != (Herdr{Session: "work", Workspace: "w2", Tab: "w2:t2", Pane: "w2:p2"}) {
		t.Fatalf("focused: %+v", focused)
	}
	if focused.Pending == nil || focused.Pending.Name != "Bash" || len(focused.Items) != 22 || !strings.HasPrefix(focused.Cursor, "s-focused:") {
		t.Errorf("focused page: pending %+v, %d items, cursor %q", focused.Pending, len(focused.Items), focused.Cursor)
	}
	// Same cursor semantics as in tmux: nothing new after it, another session's cursor resets.
	next := chat("--herdr", "work", "--after", focused.Cursor)
	if len(next.Items) != 0 || next.Reset || next.Cursor != focused.Cursor {
		t.Errorf("after: %+v", next)
	}
	// A pane: its agent, where herdr says the pane is now (moved to w1:t2).
	pane := chat("--herdr", "work", "--pane", "w1:p2", "--after", focused.Cursor)
	if !pane.Found || pane.AgentSession != "s-newest" || !pane.Reset || len(pane.Items) != 22 ||
		*pane.Herdr != (Herdr{Session: "work", Workspace: "w1", Tab: "w1:t2", Pane: "w1:p2"}) {
		t.Fatalf("pane: %+v", pane)
	}
	if gone := chat("--herdr", "work", "--pane", "w1:p9"); gone.Found || gone.Reason == "" || gone.Herdr != nil || gone.Pane != "" {
		t.Errorf("gone pane: %+v", gone)
	}
	if other := chat("--herdr", "other"); other.Found {
		t.Errorf("another session: %+v", other)
	}
	for _, args := range [][]string{
		{"--herdr", "bad name"},
		{"--herdr", "work", "--pane", "w1;p2"},
		{"--herdr", "work", "--tmux-session", "work"},
	} {
		if out, code := runCLI(t, "", append([]string{"chat"}, args...)...); code == 0 {
			t.Errorf("chat %v accepted: %s", args, out)
		}
	}
}

func TestSendKeysApproveInHerdr(t *testing.T) {
	home := testHome(t)
	noTmuxServer(t)
	log := fakeHerdr(t)
	requests := fakeHerdrSocket(t)

	if out, code := runCLI(t, "it's --session x --help <b>&\n", "send", "--herdr", "work", "--pane", "w1:p2"); code != 0 {
		t.Fatalf("send: %s", out)
	}
	if out, code := runCLI(t, "first line\nsecond line\n", "send", "--herdr", "work", "--pane", "w1:p2", "--no-enter"); code != 0 {
		t.Fatalf("send multi-line: %s", out)
	}
	if out, code := runCLI(t, "", "keys", "--herdr", "work", "--pane", "w1:p2", "Escape", "BTab", "BSpace", "C-c", "3"); code != 0 {
		t.Fatalf("keys: %s", out)
	}
	type request struct {
		Method string
		Params map[string]any
	}
	var got []request
	for _, r := range requests() {
		params, _ := r["params"].(map[string]any)
		got = append(got, request{Method: r["method"].(string), Params: params})
	}
	want := []request{
		{"pane.send_text", map[string]any{"pane_id": "w1:p2", "text": "it's --session x --help <b>&"}},
		{"pane.send_keys", map[string]any{"pane_id": "w1:p2", "keys": []any{"enter"}}},
		{"pane.send_input", map[string]any{"pane_id": "w1:p2", "text": "first line\nsecond line"}},
		{"pane.send_keys", map[string]any{"pane_id": "w1:p2", "keys": []any{"esc", "shift+tab", "backspace", "ctrl+c", "3"}}},
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("requests:\n%+v", got)
	}

	// herdr's refusal reaches the app; bad input never reaches herdr.
	if out, code := runCLI(t, "hi", "send", "--herdr", "work", "--pane", "w9:p9"); code == 0 || !strings.Contains(out, "pane w9:p9 not found") {
		t.Errorf("gone pane: %d %s", code, out)
	}
	for _, args := range [][]string{
		{"send", "--herdr", "work"},
		{"send", "--herdr", "work", "--pane", "%3"},
		{"send", "--herdr", "bad name", "--pane", "w1:p2"},
		{"keys", "--herdr", "work", "--pane", "w1:p2", "C-x"},
		{"send", "--herdr", "stopped", "--pane", "w1:p2"},
	} {
		if out, code := runCLI(t, "hi", args...); code == 0 {
			t.Errorf("%v accepted: %s", args, out)
		}
	}
	if out, code := runCLI(t, "\x1b[2~", "send", "--herdr", "work", "--pane", "w1:p2"); code == 0 {
		t.Errorf("escape sequence sent: %s", out)
	}
	sent := len(requests())

	// approve reads the screen with herdr pane read and presses the first Yes, or Esc.
	if out, code := runCLI(t, "", "approve", "--herdr", "work", "--pane", "w1:p2", "yes"); code == 0 || !strings.Contains(out, "no permission prompt") {
		t.Errorf("approve without a prompt: %d %s", code, out)
	}
	screen := filepath.Join(t.TempDir(), "screen.txt")
	os.WriteFile(screen, []byte(" Bash command\n   date > stamp.txt\n Do you want to proceed?\n ❯ 1. Yes\n   2. Yes, and don't ask again\n   3. No\n"), 0o600)
	t.Setenv("HERDR_FAKE_SCREEN", screen)
	if out, code := runCLI(t, "", "approve", "--herdr", "work", "--pane", "w1:p2", "yes"); code != 0 {
		t.Fatalf("approve yes: %s", out)
	}
	if out, code := runCLI(t, "", "approve", "--herdr", "work", "--pane", "w1:p2", "no"); code != 0 {
		t.Fatalf("approve no: %s", out)
	}
	var keys [][]any
	for _, r := range requests()[sent:] {
		keys = append(keys, r["params"].(map[string]any)["keys"].([]any))
	}
	if !reflect.DeepEqual(keys, [][]any{{"1"}, {"esc"}}) {
		t.Fatalf("approve keys: %v", keys)
	}
	if calls, _ := os.ReadFile(log); !strings.Contains(string(calls), "--session work pane read w1:p2 --source visible") {
		t.Errorf("herdr calls:\n%s", calls)
	}

	// A PermissionRequest hook waiting for the phone gets the decision instead of the screen.
	writeHerdrClaudeStatus(t, home, "claude-9", Herdr{Session: "work", Workspace: "w1", Tab: "w1:t2", Pane: "w1:p2"}, statusWaitingApproval, "", time.Now())
	store := filepath.Join(home, ".local", "state", "motty-host")
	statusFile := filepath.Join(store, "agents", "claude-claude-9.json")
	data, _ := os.ReadFile(statusFile)
	var st AgentStatus
	json.Unmarshal(data, &st)
	st.Approval = &Approval{ID: "req-h", Tool: "Bash", Detail: "git push"}
	data, _ = json.Marshal(st)
	os.WriteFile(statusFile, data, 0o600)
	os.MkdirAll(filepath.Join(store, "approvals"), 0o700)
	waiterPath := filepath.Join(store, "approvals", "req-h.json")
	data, _ = json.Marshal(waiter{Pid: os.Getpid(), Agent: "claude", Pane: "w1:p2"})
	os.WriteFile(waiterPath, data, 0o600)
	taken := make(chan string, 1)
	go func() {
		decisionPath := filepath.Join(store, "approvals", "req-h.decision")
		for i := 0; i < 100; i++ {
			if decision, err := os.ReadFile(decisionPath); err == nil {
				os.Remove(waiterPath)
				taken <- string(decision)
				return
			}
			time.Sleep(50 * time.Millisecond)
		}
		taken <- ""
	}()
	before := len(requests())
	if out, code := runCLI(t, "", "approve", "--herdr", "work", "--pane", "w1:p2", "yes"); code != 0 {
		t.Errorf("approve with a waiting hook: %s", out)
	}
	if decision := <-taken; decision != decisionAllow {
		t.Errorf("hook got %q, want allow", decision)
	}
	if len(requests()) != before {
		t.Errorf("typed into the pane although a hook waited")
	}
}

// TestHerdrPaneForReal drives a real herdr server (0.9 or newer) in a temporary HOME: a hook in a
// herdr pane, chat, send into a pane running cat, every allowed key and approve on a printed
// prompt. It starts and stops its own herdr session, so it runs only where MOTTY_REAL_HERDR=1 (CI)
// and never next to someone's real herdr sessions.
func TestHerdrPaneForReal(t *testing.T) {
	if os.Getenv("MOTTY_REAL_HERDR") != "1" {
		t.Skip("set MOTTY_REAL_HERDR=1 to run against a real herdr")
	}
	herdr, err := exec.LookPath("herdr")
	if err != nil {
		t.Fatal("MOTTY_REAL_HERDR=1 but herdr is not installed")
	}
	testHome(t)
	noTmuxServer(t)
	home := shortTempDir(t)
	t.Setenv("HOME", home)
	t.Setenv("CLAUDE_CONFIG_DIR", "")
	// herdr and motty-host's calls to it must agree on the config root (testHome empties it).
	config := filepath.Join(home, ".config")
	t.Setenv("XDG_CONFIG_HOME", config)
	const session = "motty-go"
	env := []string{"HOME=" + home, "XDG_CONFIG_HOME=" + config, "PATH=" + os.Getenv("PATH"), "SHELL=/bin/sh", "TERM=xterm-256color"}
	herdrRun := func(args ...string) []byte {
		t.Helper()
		cmd := exec.Command(herdr, append([]string{"--session", session}, args...)...)
		cmd.Env = env
		out, err := cmd.Output()
		if err != nil {
			t.Fatalf("herdr %v: %v %s", args, err, out)
		}
		return out
	}
	server := exec.Command(herdr, "--session", session, "server")
	server.Env = env
	server.SysProcAttr = &syscall.SysProcAttr{Setpgid: true}
	if err := server.Start(); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		stop := exec.Command(herdr, "session", "stop", session)
		stop.Env = env
		stop.Run()
		syscall.Kill(-server.Process.Pid, syscall.SIGKILL)
		server.Wait()
	})
	ready := false
	for i := 0; i < 50 && !ready; i++ {
		probe := exec.Command(herdr, "--session", session, "workspace", "list")
		probe.Env = env
		ready = probe.Run() == nil
		if !ready {
			time.Sleep(200 * time.Millisecond)
		}
	}
	if !ready {
		t.Fatal("herdr server did not come up")
	}
	createPane := func(label string) (workspace, tab, pane string) {
		t.Helper()
		var created struct {
			Result struct {
				Workspace struct {
					WorkspaceID string `json:"workspace_id"`
				} `json:"workspace"`
				Tab struct {
					TabID string `json:"tab_id"`
				} `json:"tab"`
				RootPane struct {
					PaneID string `json:"pane_id"`
				} `json:"root_pane"`
			} `json:"result"`
		}
		out := herdrRun("workspace", "create", "--label", label)
		if err := json.Unmarshal(out, &created); err != nil || created.Result.RootPane.PaneID == "" {
			t.Fatalf("workspace create: %v %s", err, out)
		}
		return created.Result.Workspace.WorkspaceID, created.Result.Tab.TabID, created.Result.RootPane.PaneID
	}
	screenOf := func(pane string) string {
		return string(herdrRun("pane", "read", pane, "--source", "visible"))
	}
	waitFor := func(what string, done func() bool) {
		t.Helper()
		for deadline := time.Now().Add(10 * time.Second); time.Now().Before(deadline); time.Sleep(100 * time.Millisecond) {
			if done() {
				return
			}
		}
		t.Fatalf("timed out waiting for %s", what)
	}
	hasLine := func(pane, line string) func() bool {
		return func() bool {
			for _, l := range strings.Split(screenOf(pane), "\n") {
				if strings.TrimSpace(l) == line {
					return true
				}
			}
			return false
		}
	}

	// The hook runs in the chat pane, with the variables herdr gives it.
	workspace, tab, chatPane := createPane("chat")
	var sessions struct {
		Sessions []herdrSessionInfo `json:"sessions"`
	}
	list := exec.Command(herdr, "session", "list", "--json")
	list.Env = env
	out, err := list.Output()
	if err != nil || json.Unmarshal(out, &sessions) != nil {
		t.Fatalf("session list: %v %s", err, out)
	}
	socket := ""
	for _, s := range sessions.Sessions {
		if s.Name == session {
			socket = s.SocketPath
		}
	}
	t.Setenv("HERDR_ENV", "1")
	t.Setenv("HERDR_PANE_ID", chatPane)
	t.Setenv("HERDR_WORKSPACE_ID", workspace)
	t.Setenv("HERDR_TAB_ID", tab)
	t.Setenv("HERDR_SOCKET_PATH", socket)
	transcript, _ := filepath.Abs(fixture)
	hook, _ := json.Marshal(map[string]string{
		"session_id": "s-real", "cwd": "/home/dev/motty", "hook_event_name": "UserPromptSubmit", "prompt": "Add a timeout", "transcript_path": transcript,
	})
	if out, code := runCLI(t, string(hook), "hook", "claude"); code != 0 || out != "" {
		t.Fatalf("hook: %d %s", code, out)
	}
	for _, key := range []string{"HERDR_ENV", "HERDR_PANE_ID", "HERDR_WORKSPACE_ID", "HERDR_TAB_ID", "HERDR_SOCKET_PATH"} {
		t.Setenv(key, "")
	}
	out2, code := runCLI(t, "", "chat", "--herdr", session)
	var report chatReport
	if code != 0 || json.Unmarshal([]byte(out2), &report) != nil {
		t.Fatalf("chat: %d %s", code, out2)
	}
	if !report.Found || report.AgentSession != "s-real" || report.Pane != chatPane || report.Status != statusWorking ||
		report.Herdr == nil || *report.Herdr != (Herdr{Session: session, Workspace: workspace, Tab: tab, Pane: chatPane}) || len(report.Items) == 0 {
		hookLog, _ := os.ReadFile(filepath.Join(home, ".local", "state", "motty-host", "hook.log"))
		var statuses []string
		files, _ := filepath.Glob(filepath.Join(home, ".local", "state", "motty-host", "agents", "*"))
		for _, file := range files {
			data, _ := os.ReadFile(file)
			statuses = append(statuses, string(data))
		}
		t.Fatalf("chat report: %s\nsession list: %s\nhook.log: %s\nstatuses: %v", out2, out, hookLog, statuses)
	}

	// send types into the pane: cat writes what it gets to a file.
	typed := filepath.Join(home, "typed.txt")
	herdrRun("pane", "run", chatPane, "echo ready; cat > "+typed)
	waitFor("cat", hasLine(chatPane, "ready"))
	if out, code := runCLI(t, "it's \"quoted\" $HOME --session x --help\n", "send", "--herdr", session, "--pane", chatPane); code != 0 {
		t.Fatalf("send: %s", out)
	}
	if out, code := runCLI(t, "first line\nsecond line\n", "send", "--herdr", session, "--pane", chatPane); code != 0 {
		t.Fatalf("send multi-line: %s", out)
	}
	want := "it's \"quoted\" $HOME --session x --help\nfirst line\nsecond line\n"
	waitFor("typed text", func() bool { data, _ := os.ReadFile(typed); return string(data) == want })

	// Every key motty sends has a herdr name herdr accepts.
	_, _, keysPane := createPane("keys")
	var names []string
	for key := range allowedKeys {
		if key != "C-c" {
			names = append(names, key)
		}
	}
	if out, code := runCLI(t, "", append([]string{"keys", "--herdr", session, "--pane", keysPane}, names...)...); code != 0 {
		t.Fatalf("keys %v: %s", names, out)
	}

	// approve finds the prompt on herdr's screen and presses its first Yes.
	_, _, approvePane := createPane("approve")
	answered := filepath.Join(home, "answered.txt")
	herdrRun("pane", "run", approvePane, "printf '%s\\n' 'Do you want to proceed?' '❯ 1. Yes' '  2. No'; cat > "+answered)
	waitFor("the prompt", hasLine(approvePane, "2. No"))
	if out, code := runCLI(t, "", "approve", "--herdr", session, "--pane", approvePane, "yes"); code != 0 {
		t.Fatalf("approve: %s", out)
	}
	if out, code := runCLI(t, "", "keys", "--herdr", session, "--pane", approvePane, "Enter"); code != 0 {
		t.Fatalf("enter: %s", out)
	}
	waitFor("the answer", func() bool { data, _ := os.ReadFile(answered); return string(data) == "1\n" })

	// Ctrl+C ends cat; the shell prints its prompt again.
	if out, code := runCLI(t, "", "keys", "--herdr", session, "--pane", chatPane, "C-c"); code != 0 {
		t.Fatalf("C-c: %s", out)
	}
	herdrRun("pane", "run", chatPane, "echo after-cat")
	waitFor("the shell after C-c", hasLine(chatPane, "after-cat"))

	if out, code := runCLI(t, "hi", "send", "--herdr", session, "--pane", "w99:p99"); code == 0 {
		t.Errorf("a pane that does not exist accepted: %s", out)
	}
}
