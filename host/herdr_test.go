package main

import (
	"encoding/json"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
)

// The fixtures in testdata/herdr are herdr 0.9.5's answers for a session with two workspaces of
// two tabs each, after `tab focus w2:t2` (paths redacted, an agent added to pane w1:p2).
func readFixture(t *testing.T, name string) []byte {
	t.Helper()
	data, err := os.ReadFile(filepath.Join("testdata", "herdr", name))
	if err != nil {
		t.Fatal(err)
	}
	return data
}

func TestParseHerdrTree(t *testing.T) {
	tree, err := parseHerdrTree(readFixture(t, "workspace-list.json"), readFixture(t, "tab-list.json"), readFixture(t, "pane-list.json"))
	if err != nil {
		t.Fatal(err)
	}
	want := []herdrWorkspace{
		{ID: "w1", Label: "alpha", Focused: false, AgentStatus: "working", Tabs: []herdrTab{
			{ID: "w1:t1", Label: "1", Active: true, AgentStatus: "unknown", Panes: []herdrPane{
				{ID: "w1:p1", AgentStatus: "unknown", Cwd: "/home/dev"},
			}},
			{ID: "w1:t2", Label: "build", Active: false, AgentStatus: "working", Panes: []herdrPane{
				{ID: "w1:p2", Label: "✳ Fix the flaky test", Agent: "claude", AgentStatus: "working", Cwd: "/home/dev/motty"},
			}},
		}},
		{ID: "w2", Label: "beta", Focused: true, AgentStatus: "unknown", Tabs: []herdrTab{
			{ID: "w2:t1", Label: "1", Active: false, AgentStatus: "unknown", Panes: []herdrPane{
				{ID: "w2:p1", AgentStatus: "unknown", Cwd: "/home/dev"},
			}},
			{ID: "w2:t2", Label: "logs", Active: true, AgentStatus: "unknown", Panes: []herdrPane{
				{ID: "w2:p2", Focused: true, AgentStatus: "unknown", Cwd: "/home/dev"},
			}},
		}},
	}
	if !reflect.DeepEqual(tree, want) {
		got, _ := json.MarshalIndent(tree, "", "  ")
		t.Fatalf("tree:\n%s", got)
	}
}

func TestParseHerdrTreeEdgeCases(t *testing.T) {
	// A fresh session has no workspaces; ids that are not herdr's are dropped; empty labels fall
	// back to the id.
	empty, err := parseHerdrTree(
		[]byte(`{"id":"cli:workspace:list","result":{"type":"workspace_list","workspaces":[]}}`),
		[]byte(`{"id":"cli:tab:list","result":{"tabs":[],"type":"tab_list"}}`),
		[]byte(`{"id":"cli:pane:list","result":{"panes":[],"type":"pane_list"}}`),
	)
	if err != nil || len(empty) != 0 || empty == nil {
		t.Fatalf("empty session: %#v, %v", empty, err)
	}
	odd, err := parseHerdrTree(
		[]byte(`{"result":{"workspaces":[{"workspace_id":"w1","label":"","focused":true,"active_tab_id":"w1:t1"},{"workspace_id":"w1'; rm","label":"evil"}]}}`),
		[]byte(`{"result":{"tabs":[{"tab_id":"w1:t1","workspace_id":"w1","label":""}]}}`),
		[]byte(`{"result":{"panes":[{"pane_id":"w1 p1","tab_id":"w1:t1"}]}}`),
	)
	if err != nil {
		t.Fatal(err)
	}
	want := []herdrWorkspace{{ID: "w1", Label: "w1", Focused: true, Tabs: []herdrTab{{ID: "w1:t1", Label: "w1:t1", Active: true, Panes: []herdrPane{}}}}}
	if !reflect.DeepEqual(odd, want) {
		t.Fatalf("odd ids: %#v", odd)
	}
	if _, err := parseHerdrTree(readFixture(t, "agent-not-found.json"), nil, nil); err == nil || !strings.Contains(err.Error(), "agent target w2:p2 not found") {
		t.Fatalf("an error answer must say why: %v", err)
	}
}

func TestParseHerdrSessions(t *testing.T) {
	sessions, err := parseHerdrSessions(readFixture(t, "session-list.json"))
	if err != nil {
		t.Fatal(err)
	}
	want := []herdrSessionInfo{
		{Name: "default", Running: false, SocketPath: "/home/dev/.config/herdr/herdr.sock"},
		{Name: "work", Running: true, SocketPath: "/home/dev/.config/herdr/sessions/work/herdr.sock"},
	}
	if !reflect.DeepEqual(sessions, want) {
		t.Fatalf("sessions: %#v", sessions)
	}
}

// fakeHerdr answers like herdr 0.9.5 from the fixtures, for the session "work", and logs every
// call to the returned file.
const fakeHerdrScript = `#!/bin/sh
echo "$*" >> "$HERDR_FAKE_LOG"
d="$HERDR_FAKE_DIR"
case "$*" in
  "session list --json") cat "${HERDR_FAKE_SESSIONS:-$d/session-list.json}" ;;
  "--session work workspace list") cat "$d/workspace-list.json" ;;
  "--session work tab list") cat "$d/tab-list.json" ;;
  "--session work pane list") cat "${HERDR_FAKE_PANES:-$d/pane-list.json}" ;;
  "--session work pane get w2:p2") cat "$d/pane-get.json" ;;
  "--session work pane get w1:p2") sed 's/w2:p2/w1:p2/; s/w2:t2/w1:t2/; s/"w2"/"w1"/' "$d/pane-get.json" ;;
  "--session work pane read "*) if [ -n "$HERDR_FAKE_SCREEN" ]; then cat "$HERDR_FAKE_SCREEN"; else printf 'claude is working\n'; fi ;;
  "--session work workspace focus w1"|"--session work workspace focus w2"|"--session work tab focus "*) echo '{"id":"cli","result":{"type":"ok"}}' ;;
  "--session work agent focus "*) cat "$d/agent-not-found.json"; exit 1 ;;
  "session stop work --json") echo '{"stopped":true,"session":{"name":"work","running":false}}' ;;
  *) echo '{"error":{"code":"workspace_not_found","message":"workspace w9 not found"},"id":"cli"}'; exit 1 ;;
esac
`

func fakeHerdr(t *testing.T) string {
	t.Helper()
	dir := t.TempDir()
	bin := filepath.Join(dir, "herdr")
	if err := os.WriteFile(bin, []byte(fakeHerdrScript), 0o755); err != nil {
		t.Fatal(err)
	}
	fixtures, err := filepath.Abs(filepath.Join("testdata", "herdr"))
	if err != nil {
		t.Fatal(err)
	}
	log := filepath.Join(dir, "calls.log")
	t.Setenv("HERDR_BIN_PATH", bin)
	t.Setenv("HERDR_FAKE_DIR", fixtures)
	t.Setenv("HERDR_FAKE_LOG", log)
	t.Setenv("HERDR_FAKE_SESSIONS", "")
	t.Setenv("HERDR_FAKE_PANES", "")
	t.Setenv("HERDR_FAKE_SCREEN", "")
	return log
}

// inHerdrPane sets the variables herdr gives every pane.
func inHerdrPaneEnv(t *testing.T, pane, workspace, tab string) {
	t.Setenv("HERDR_ENV", "1")
	t.Setenv("HERDR_PANE_ID", pane)
	t.Setenv("HERDR_WORKSPACE_ID", workspace)
	t.Setenv("HERDR_TAB_ID", tab)
	t.Setenv("HERDR_SOCKET_PATH", "/home/dev/.config/herdr/sessions/work/herdr.sock")
	t.Setenv("HERDR_SESSION", "")
}

func TestHookInHerdrListsAgentInItsPane(t *testing.T) {
	testHome(t)
	fakeHerdr(t)
	// Started in w1:t1 and moved to w1:t2 since: herdr's answer wins over the launch variables.
	inHerdrPaneEnv(t, "w1:p2", "w1", "w1:t1")

	out, code := runCLI(t, `{"session_id":"s-1","cwd":"/home/dev/motty","hook_event_name":"Stop","last_assistant_message":"Tests pass."}`, "hook", "claude")
	if code != 0 || out != "" {
		t.Fatalf("hook printed %q (exit %d)", out, code)
	}

	out, code = runCLI(t, "", "sessions", "--json")
	if code != 0 {
		t.Fatalf("sessions failed (%d): %s", code, out)
	}
	var report sessionsReport
	if err := json.Unmarshal([]byte(out), &report); err != nil {
		t.Fatalf("%v:\n%s", err, out)
	}
	if !report.Herdr {
		t.Fatalf("herdr not reported:\n%s", out)
	}
	var work *sessionEntry
	for i, s := range report.Sessions {
		if s.Multiplexer == "herdr" && s.Name == "default" || s.Name == "bad name" {
			t.Errorf("listed a stopped or invalid session: %+v", s)
		}
		if s.Multiplexer == "herdr" && s.Name == "work" {
			work = &report.Sessions[i]
		}
	}
	if work == nil {
		t.Fatalf("no herdr session work:\n%s", out)
	}
	if work.Windows != 2 || len(work.Workspaces) != 2 || !work.Workspaces[1].Focused || len(work.Workspaces[0].Tabs) != 2 {
		t.Fatalf("tree:\n%s", out)
	}
	if len(work.Agents) != 1 {
		t.Fatalf("agents:\n%s", out)
	}
	agent := work.Agents[0]
	if agent.Agent != "claude" || agent.Status != statusDone || agent.Workspace != "w1" || agent.Window != "w1:t2" || agent.Pane != "w1:p2" ||
		agent.Title != "Fix the flaky test" || agent.LastReply != "Tests pass." {
		t.Fatalf("agent: %+v", agent)
	}

	// The event carries the herdr place instead of a tmux one.
	out, _ = runCLI(t, "", "events")
	var events eventsReport
	if err := json.Unmarshal([]byte(out), &events); err != nil || len(events.Events) != 1 {
		t.Fatalf("events: %v\n%s", err, out)
	}
	if got := events.Events[0]; got.Herdr == nil || *got.Herdr != (Herdr{Session: "work", Workspace: "w1", Tab: "w1:t2", Pane: "w1:p2"}) || got.Tmux != (Tmux{}) {
		t.Fatalf("event place: %+v", got)
	}
}

func TestHookInGoneHerdrPaneIsIgnored(t *testing.T) {
	home := testHome(t)
	fakeHerdr(t)
	inHerdrPaneEnv(t, "w1 p9", "w1", "w1:t1")
	runCLI(t, `{"session_id":"s-2","hook_event_name":"Stop"}`, "hook", "claude")
	if _, err := os.Stat(filepath.Join(home, ".local", "state", "motty-host", "events.jsonl")); !os.IsNotExist(err) {
		t.Fatalf("an invalid pane id was recorded (%v)", err)
	}
}

func TestFocusHerdr(t *testing.T) {
	testHome(t)
	log := fakeHerdr(t)
	focus := func(args ...string) actionReport {
		t.Helper()
		out, code := runCLI(t, "", append([]string{"focus", "--json"}, args...)...)
		var report actionReport
		if code != 0 || json.Unmarshal([]byte(out), &report) != nil {
			t.Fatalf("focus %v: exit %d\n%s", args, code, out)
		}
		return report
	}
	if r := focus("--herdr", "work", "--workspace", "w2"); !r.OK {
		t.Fatalf("workspace: %+v", r)
	}
	if r := focus("--herdr", "work", "--tab", "w1:t2"); !r.OK {
		t.Fatalf("tab: %+v", r)
	}
	// A pane without an agent herdr knows of: its tab is focused, agent focus may fail.
	if r := focus("--herdr", "work", "--pane", "w2:p2"); !r.OK {
		t.Fatalf("pane: %+v", r)
	}
	if r := focus("--herdr", "work", "--workspace", "w9"); r.OK || r.Error != "workspace w9 not found" {
		t.Fatalf("herdr's refusal must reach the app: %+v", r)
	}
	if r := focus("--herdr", "work", "--workspace", "w1;reboot"); r.OK {
		t.Fatalf("invalid id accepted: %+v", r)
	}
	if r := focus("--herdr", "bad name", "--workspace", "w1"); r.OK {
		t.Fatalf("invalid session accepted: %+v", r)
	}
	if r := focus("--herdr", "work", "--workspace", "w1", "--tab", "w1:t1"); r.OK {
		t.Fatalf("two targets accepted: %+v", r)
	}
	calls, _ := os.ReadFile(log)
	want := "--session work workspace focus w2\n" +
		"--session work tab focus w1:t2\n" +
		"--session work pane get w2:p2\n" +
		"--session work tab focus w2:t2\n" +
		"--session work agent focus w2:p2\n" +
		"--session work workspace focus w9\n"
	if string(calls) != want {
		t.Fatalf("herdr calls:\n%s", calls)
	}
}

func TestInHerdrPane(t *testing.T) {
	vars := map[string]string{}
	e := newEnv(t.TempDir(), func(key string) string { return vars[key] })
	if inHerdrPane(e) {
		t.Fatal("no herdr variables, but in herdr")
	}
	vars["HERDR_PANE_ID"] = "w1:p1"
	if !inHerdrPane(e) {
		t.Fatal("herdr pane outside tmux not recognized")
	}
}
