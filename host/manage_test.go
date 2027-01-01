package main

import (
	"encoding/json"
	"os"
	"os/exec"
	"reflect"
	"slices"
	"strings"
	"syscall"
	"testing"
	"time"
)

// manage runs a Spaces-menu command with --json and returns its report.
func manage(t *testing.T, args ...string) createdReport {
	t.Helper()
	out, code := runCLI(t, "", append(args, "--json")...)
	var report createdReport
	if code != 0 || json.Unmarshal([]byte(out), &report) != nil {
		t.Fatalf("%v: exit %d\n%s", args, code, out)
	}
	return report
}

// TestManageTmux closes, kills, renames and creates against a private tmux server.
func TestManageTmux(t *testing.T) {
	tmux, err := exec.LookPath("tmux")
	if err != nil {
		t.Skip("tmux not installed")
	}
	testHome(t)
	noTmuxServer(t)
	run := func(args ...string) string {
		t.Helper()
		out, err := exec.Command(tmux, args...).CombinedOutput()
		if err != nil {
			t.Fatalf("tmux %v: %v %s", args, err, out)
		}
		return strings.TrimSpace(string(out))
	}
	sessions := func() []string { return strings.Split(run("list-sessions", "-F", "#{session_name}"), "\n") }
	run("new-session", "-d", "-s", "motty-manage", "-x", "80", "-y", "24")
	run("new-session", "-d", "-s", "motty-manage-two", "-x", "80", "-y", "24")
	t.Cleanup(func() { exec.Command(tmux, "kill-server").Run() })

	// new opens a named window and reports it with its pane.
	created := manage(t, "new", "--tmux-session", "motty-manage", "--name", "logs")
	if !created.OK || created.Window != "motty-manage:1" || !strings.HasPrefix(created.Pane, "%") {
		t.Fatalf("new: %+v", created)
	}
	if windows := run("list-windows", "-t", "=motty-manage", "-F", "#{window_index} #{window_name} #{window_active}"); !strings.Contains(windows, "1 logs 1") {
		t.Fatalf("windows after new:\n%s", windows)
	}

	// close kills just that pane, and with it its window.
	if r := manage(t, "close", "--pane", created.Pane); !r.OK {
		t.Fatalf("close pane: %+v", r)
	}
	if windows := run("list-windows", "-t", "=motty-manage", "-F", "#{window_name}"); strings.Contains(windows, "logs") {
		t.Fatalf("window still there:\n%s", windows)
	}
	if r := manage(t, "close", "--pane", created.Pane); r.OK || !strings.Contains(r.Error, "gone") {
		t.Fatalf("a gone pane must be refused: %+v", r)
	}

	// rename takes the exact session; names tmux would change are refused before tmux runs.
	if r := manage(t, "rename", "--tmux-session", "motty-manage", "--name", "motty renamed"); !r.OK {
		t.Fatalf("rename: %+v", r)
	}
	for _, name := range []string{"a:b", "a.b", "-x", " ", "tab\there"} {
		if r := manage(t, "rename", "--tmux-session", "motty renamed", "--name", name); r.OK {
			t.Fatalf("name %q accepted", name)
		}
	}
	if got := sessions(); !slices.Equal(got, []string{"motty renamed", "motty-manage-two"}) {
		t.Fatalf("sessions after rename: %q", got)
	}

	// kill never takes a prefix for the name, so a stale list cannot end another session.
	if r := manage(t, "kill", "--tmux-session", "motty-manage"); r.OK {
		t.Fatalf("a prefix of motty-manage-two killed it: %+v", r)
	}
	if r := manage(t, "kill", "--tmux-session", "motty renamed"); !r.OK {
		t.Fatalf("kill: %+v", r)
	}
	if got := sessions(); !slices.Equal(got, []string{"motty-manage-two"}) {
		t.Fatalf("sessions after kill: %q", got)
	}
}

// TestManageHerdr checks what reaches herdr's socket and CLI for each command, with fakes.
func TestManageHerdr(t *testing.T) {
	testHome(t)
	noTmuxServer(t)
	log := fakeHerdr(t)
	requests := fakeHerdrSocket(t)

	for _, args := range [][]string{
		{"close", "--herdr", "work", "--workspace", "w2"},
		{"close", "--herdr", "work", "--tab", "w1:t2"},
		{"close", "--herdr", "work", "--pane", "w1:p2"},
		{"rename", "--herdr", "work", "--workspace", "w1", "--name", "api --help"},
		{"rename", "--herdr", "work", "--tab", "w1:t2", "--name", "<logs> & more"},
		{"rename", "--herdr", "work", "--pane", "w1:p2", "--name", "server"},
	} {
		if r := manage(t, args...); !r.OK {
			t.Fatalf("%v: %+v", args, r)
		}
	}
	workspace := manage(t, "new", "--herdr", "work", "--name", "docs")
	if workspace != (createdReport{Version: jsonVersion, OK: true, Workspace: "w3", Tab: "w3:t1", Pane: "w3:p1"}) {
		t.Fatalf("new workspace: %+v", workspace)
	}
	tab := manage(t, "new", "--herdr", "work", "--workspace", "w1")
	if tab != (createdReport{Version: jsonVersion, OK: true, Workspace: "w1", Tab: "w1:t3", Pane: "w1:p5"}) {
		t.Fatalf("new tab: %+v", tab)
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
		{"workspace.close", map[string]any{"workspace_id": "w2"}},
		{"tab.close", map[string]any{"tab_id": "w1:t2"}},
		{"pane.close", map[string]any{"pane_id": "w1:p2"}},
		{"workspace.rename", map[string]any{"workspace_id": "w1", "label": "api --help"}},
		{"tab.rename", map[string]any{"tab_id": "w1:t2", "label": "<logs> & more"}},
		{"pane.rename", map[string]any{"pane_id": "w1:p2", "label": "server"}},
		{"workspace.create", map[string]any{"focus": false, "label": "docs"}},
		{"tab.create", map[string]any{"focus": false, "workspace_id": "w1"}},
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("requests:\n%+v", got)
	}

	// kill stops the running session through herdr's CLI.
	os.Remove(log)
	if r := manage(t, "kill", "--herdr", "work"); !r.OK {
		t.Fatalf("kill: %+v", r)
	}
	if calls, _ := os.ReadFile(log); string(calls) != "session list --json\nsession stop work --json\n" {
		t.Fatalf("herdr calls for kill:\n%s", calls)
	}

	// herdr's refusals reach the app; bad input never reaches herdr.
	if r := manage(t, "close", "--herdr", "work", "--workspace", "w9"); r.OK || r.Error != "workspace w9 not found" {
		t.Fatalf("herdr's refusal: %+v", r)
	}
	before := len(requests())
	for _, args := range [][]string{
		{"close", "--herdr", "work"},
		{"close", "--herdr", "work", "--workspace", "w1", "--tab", "w1:t1"},
		{"close", "--herdr", "work", "--workspace", "w1;reboot"},
		{"close", "--herdr", "bad name", "--workspace", "w1"},
		{"rename", "--herdr", "work", "--tab", "w1:t2", "--name", ""},
		{"rename", "--herdr", "work", "--tab", "w1:t2", "--name", "two\nlines"},
		{"new", "--herdr", "work", "--workspace", "w1 w2"},
		{"kill", "--herdr", "stopped"},
		{"kill", "--herdr", "default"},
	} {
		if r := manage(t, args...); r.OK {
			t.Errorf("%v accepted: %+v", args, r)
		}
	}
	if len(requests()) != before {
		t.Fatalf("refused commands reached herdr: %+v", requests()[before:])
	}
	for _, args := range [][]string{
		{"kill", "--tmux-session", "a", "--herdr", "work"},
		{"kill"},
		{"rename", "--name", "x"},
		{"new", "--tmux-session", "a", "--workspace", "w1"},
	} {
		if out, code := runCLI(t, "", args...); code == 0 {
			t.Errorf("%v: usage error expected: %s", args, out)
		}
	}
}

// TestManageHerdrForReal runs every Spaces-menu command against a real herdr server (0.9 or
// newer) in a temporary HOME, only where MOTTY_REAL_HERDR=1 (CI).
func TestManageHerdrForReal(t *testing.T) {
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
	config := home + "/.config"
	t.Setenv("XDG_CONFIG_HOME", config)
	const session = "motty-manage"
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
	type labelled struct {
		WorkspaceID string `json:"workspace_id"`
		TabID       string `json:"tab_id"`
		PaneID      string `json:"pane_id"`
		Label       string `json:"label"`
		Focused     bool   `json:"focused"`
	}
	list := func(kind string) []labelled {
		t.Helper()
		var result struct {
			Workspaces []labelled `json:"workspaces"`
			Tabs       []labelled `json:"tabs"`
			Panes      []labelled `json:"panes"`
		}
		if err := herdrResult(herdrRun(kind, "list"), &result); err != nil {
			t.Fatalf("%s list: %v", kind, err)
		}
		return slices.Concat(result.Workspaces, result.Tabs, result.Panes)
	}
	find := func(kind, id string) (labelled, bool) {
		for _, item := range list(kind) {
			if item.WorkspaceID == id && kind == "workspace" || item.TabID == id && kind == "tab" || item.PaneID == id && kind == "pane" {
				return item, true
			}
		}
		return labelled{}, false
	}
	herdrRun("workspace", "create", "--label", "first")
	focused := func() string {
		for _, w := range list("workspace") {
			if w.Focused {
				return w.WorkspaceID
			}
		}
		return ""
	}
	before := focused()

	// new: a workspace, then a tab in it; herdr's focus stays put.
	workspace := manage(t, "new", "--herdr", session, "--name", "second")
	if !workspace.OK || workspace.Workspace == "" || workspace.Tab == "" || workspace.Pane == "" {
		t.Fatalf("new workspace: %+v", workspace)
	}
	if w, ok := find("workspace", workspace.Workspace); !ok || w.Label != "second" {
		t.Fatalf("new workspace in herdr: %+v %v", w, ok)
	}
	if now := focused(); now != before {
		t.Fatalf("new moved the focus from %s to %s", before, now)
	}
	tab := manage(t, "new", "--herdr", session, "--workspace", workspace.Workspace, "--name", "extra")
	if !tab.OK || tab.Workspace != workspace.Workspace || tab.Tab == "" || tab.Pane == "" {
		t.Fatalf("new tab: %+v", tab)
	}

	// rename goes through the socket: herdr's CLI would read --help itself.
	if r := manage(t, "rename", "--herdr", session, "--tab", tab.Tab, "--name", "logs --help"); !r.OK {
		t.Fatalf("rename tab: %+v", r)
	}
	if got, _ := find("tab", tab.Tab); got.Label != "logs --help" {
		t.Fatalf("tab label: %+v", got)
	}
	if r := manage(t, "rename", "--herdr", session, "--workspace", workspace.Workspace, "--name", "api & docs"); !r.OK {
		t.Fatalf("rename workspace: %+v", r)
	}
	if got, _ := find("workspace", workspace.Workspace); got.Label != "api & docs" {
		t.Fatalf("workspace label: %+v", got)
	}
	if r := manage(t, "rename", "--herdr", session, "--pane", tab.Pane, "--name", "server"); !r.OK {
		t.Fatalf("rename pane: %+v", r)
	}

	// close: the tab's only pane takes the tab with it, then the workspace.
	if r := manage(t, "close", "--herdr", session, "--pane", tab.Pane); !r.OK {
		t.Fatalf("close pane: %+v", r)
	}
	if _, ok := find("tab", tab.Tab); ok {
		t.Fatalf("tab %s survived its last pane", tab.Tab)
	}
	if r := manage(t, "close", "--herdr", session, "--tab", tab.Tab); r.OK {
		t.Fatalf("closing a closed tab: %+v", r)
	}
	second := manage(t, "new", "--herdr", session, "--workspace", workspace.Workspace)
	if r := manage(t, "close", "--herdr", session, "--tab", second.Tab); !r.OK {
		t.Fatalf("close tab: %+v", r)
	}
	if r := manage(t, "close", "--herdr", session, "--workspace", workspace.Workspace); !r.OK {
		t.Fatalf("close workspace: %+v", r)
	}
	if _, ok := find("workspace", workspace.Workspace); ok {
		t.Fatalf("workspace %s still there", workspace.Workspace)
	}
	if r := manage(t, "close", "--herdr", session, "--workspace", "w99"); r.OK {
		t.Fatalf("a workspace that does not exist: %+v", r)
	}

	// kill stops the session; herdr keeps it listed as stopped.
	if r := manage(t, "kill", "--herdr", session); !r.OK {
		t.Fatalf("kill: %+v", r)
	}
	h := &herdrClient{bin: herdr}
	sessions, err := h.sessions()
	if err != nil {
		t.Fatal(err)
	}
	for _, s := range sessions {
		if s.Name == session && s.Running {
			t.Fatalf("session %s still running after kill", session)
		}
	}
	if r := manage(t, "kill", "--herdr", session); r.OK {
		t.Fatalf("killing a stopped session: %+v", r)
	}
}
