package main

import (
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// observedHerdr sets up herdr panes that report a Claude Code session without motty-host hooks
// (testdata/herdr/pane-list-claude-session.json), with transcripts for s-seen and, by path, for
// w2:p2. It returns the home directory.
func observedHerdr(t *testing.T) string {
	t.Helper()
	home := testHome(t)
	noTmuxServer(t)
	fakeHerdr(t)
	t.Setenv("CLAUDE_CONFIG_DIR", "")
	data, err := os.ReadFile(fixture)
	if err != nil {
		t.Fatal(err)
	}
	projects := filepath.Join(home, ".claude", "projects", "-home-dev-motty")
	if err := os.MkdirAll(projects, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(projects, "s-seen.jsonl"), data, 0o644); err != nil {
		t.Fatal(err)
	}
	// The one for a pane whose process herdr does not detect (no agent, only the session).
	if err := os.WriteFile(filepath.Join(projects, "s-undetected.jsonl"), data, 0o644); err != nil {
		t.Fatal(err)
	}
	// The one for a pane that was hooked under another session id.
	if err := os.WriteFile(filepath.Join(projects, "s-hooked-herdr.jsonl"), data, 0o644); err != nil {
		t.Fatal(err)
	}
	pathTranscript := filepath.Join(t.TempDir(), "session-file.jsonl")
	if err := os.WriteFile(pathTranscript, data, 0o644); err != nil {
		t.Fatal(err)
	}
	fixtureList, err := os.ReadFile(filepath.Join("testdata", "herdr", "pane-list-claude-session.json"))
	if err != nil {
		t.Fatal(err)
	}
	panes := filepath.Join(t.TempDir(), "pane-list.json")
	if err := os.WriteFile(panes, []byte(strings.ReplaceAll(string(fixtureList), "@TRANSCRIPT@", pathTranscript)), 0o600); err != nil {
		t.Fatal(err)
	}
	t.Setenv("HERDR_FAKE_PANES", panes)
	return home
}

func TestSessionsListClaudeCodeSeenByHerdr(t *testing.T) {
	home := observedHerdr(t)
	// w1:p4 has a hook status: the hooks win over what herdr reports for the pane.
	hooked, _ := filepath.Abs(fixture)
	writeHerdrClaudeStatus(t, home, "s-hooked-hook", Herdr{Session: "work", Workspace: "w1", Tab: "w1:t1", Pane: "w1:p4"}, statusWorking, hooked, time.Now())

	out, code := runCLI(t, "", "sessions", "--json")
	var report sessionsReport
	if code != 0 || json.Unmarshal([]byte(out), &report) != nil {
		t.Fatalf("sessions (%d): %s", code, out)
	}
	var agents []sessionAgent
	for _, s := range report.Sessions {
		if s.Multiplexer == "herdr" && s.Name == "work" {
			agents = s.Agents
		}
	}
	byPane := map[string]sessionAgent{}
	for _, agent := range agents {
		byPane[agent.Pane] = agent
	}
	// Not listed: codex, Claude Code without a session, and one whose transcript does not exist yet.
	if len(byPane) != 4 {
		t.Fatalf("agents: %+v", agents)
	}
	seen := byPane["w1:p2"]
	if seen.Agent != "claude" || seen.AgentSession != "s-seen" || seen.Status != statusDone || seen.Category != categoryTaskComplete ||
		seen.Workspace != "w1" || seen.Window != "w1:t2" || seen.Title != "Seen by herdr" || seen.Cwd != "/home/dev/motty" {
		t.Errorf("seen by herdr: %+v", seen)
	}
	if updated, err := time.Parse(time.RFC3339, seen.Updated); err != nil || time.Since(updated) > time.Hour {
		t.Errorf("updated should be the transcript's modification time: %q (%v)", seen.Updated, err)
	}
	if undetected := byPane["w2:p4"]; undetected.Agent != "claude" || undetected.AgentSession != "s-undetected" || undetected.Status != statusIdle {
		t.Errorf("session without a detected agent: %+v", undetected)
	}
	byPath := byPane["w2:p2"]
	if byPath.AgentSession != "session-file" || byPath.Status != statusWaitingInput || byPath.Window != "w2:t2" {
		t.Errorf("session file: %+v", byPath)
	}
	if hook := byPane["w1:p4"]; hook.AgentSession != "s-hooked-hook" || hook.Status != statusWorking {
		t.Errorf("hook status must win: %+v", hook)
	}
}

func TestChatReadsClaudeCodeSeenByHerdr(t *testing.T) {
	observedHerdr(t)
	chat := func(args ...string) chatReport {
		t.Helper()
		out, code := runCLI(t, "", append([]string{"chat", "--herdr", "work"}, args...)...)
		var report chatReport
		if code != 0 || json.Unmarshal([]byte(out), &report) != nil {
			t.Fatalf("chat %v: exit %d\n%s", args, code, out)
		}
		return report
	}
	byID := chat("--pane", "w1:p2")
	if !byID.Found || byID.AgentSession != "s-seen" || byID.Agent != "claude" || len(byID.Items) == 0 ||
		byID.Herdr == nil || *byID.Herdr != (Herdr{Session: "work", Workspace: "w1", Tab: "w1:t2", Pane: "w1:p2"}) ||
		!strings.HasPrefix(byID.Cursor, "s-seen:") || byID.Project != "motty" {
		t.Fatalf("by session id: %+v", byID)
	}
	if next := chat("--pane", "w1:p2", "--after", byID.Cursor); len(next.Items) != 0 || next.Reset || next.Cursor != byID.Cursor {
		t.Errorf("after: %+v", next)
	}
	// Without a pane: the Claude Code in the pane with herdr's focus, found by its session file.
	focused := chat()
	if !focused.Found || focused.AgentSession != "session-file" || focused.Pane != "w2:p2" || len(focused.Items) == 0 {
		t.Fatalf("focused: %+v", focused)
	}
	for _, pane := range []string{"w2:p3", "w2:p1", "w1:p1"} {
		if report := chat("--pane", pane); report.Found || report.Reason == "" {
			t.Errorf("pane %s has no readable Claude Code session: %+v", pane, report)
		}
	}
}

func TestHerdrClaudeSession(t *testing.T) {
	for _, test := range []struct {
		name         string
		pane         herdrPaneInfo
		wantID, path string
	}{
		{"id", herdrPaneInfo{Agent: "claude", AgentSession: &herdrAgentSession{Kind: "id", Value: "abc"}}, "abc", ""},
		{"path", herdrPaneInfo{Agent: "claude", AgentSession: &herdrAgentSession{Kind: "path", Value: "/x/y/abc.jsonl"}}, "abc", "/x/y/abc.jsonl"},
		{"agent only in the session", herdrPaneInfo{AgentSession: &herdrAgentSession{Agent: "claude", Kind: "id", Value: "abc"}}, "abc", ""},
		{"no agent at all", herdrPaneInfo{AgentSession: &herdrAgentSession{Kind: "id", Value: "abc"}}, "", ""},
		{"no session", herdrPaneInfo{Agent: "claude"}, "", ""},
		{"empty value", herdrPaneInfo{Agent: "claude", AgentSession: &herdrAgentSession{Kind: "id"}}, "", ""},
		{"other agent", herdrPaneInfo{Agent: "codex", AgentSession: &herdrAgentSession{Agent: "codex", Kind: "id", Value: "abc"}}, "", ""},
		{"session of another agent", herdrPaneInfo{Agent: "claude", AgentSession: &herdrAgentSession{Agent: "codex", Kind: "id", Value: "abc"}}, "", ""},
	} {
		if id, path := herdrClaudeSession(test.pane); id != test.wantID || path != test.path {
			t.Errorf("%s: got %q, %q", test.name, id, path)
		}
	}
}
