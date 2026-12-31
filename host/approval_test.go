package main

import (
	"encoding/json"
	"fmt"
	"os"
	"os/exec"
	"strings"
	"testing"
	"time"
)

// fakeClaude stands in for Claude Code in a tmux pane: it shows a permission dialog like Claude
// Code 2.1's, waits for a key and clears the screen.
const fakeClaude = `
import os, sys, termios, time, tty
print("Do you want to proceed?\n \u276f 1. Yes\n   2. Yes, and don't ask again\n   3. No")
sys.stdout.flush()
old = termios.tcgetattr(0)
tty.setraw(0)
key = os.read(0, 1)
termios.tcsetattr(0, termios.TCSADRAIN, old)
print("\033[2J\033[H" + "key " + repr(key))
sys.stdout.flush()
line = sys.stdin.readline().strip()
print("line " + line)
sys.stdout.flush()
time.sleep(600)
`

// TestApprovalRoundTrip drives the phone's path against a real tmux server: a PermissionRequest
// hook waits, `answer allow` reaches it and comes out as the hook's decision; a second request is
// answered in the pane and the hook lets go.
func TestApprovalRoundTrip(t *testing.T) {
	tmux, err := exec.LookPath("tmux")
	if err != nil {
		t.Skip("tmux not installed")
	}
	python, err := exec.LookPath("python3")
	if err != nil {
		t.Skip("python3 not installed")
	}
	testHome(t)
	saved := approvalWait
	approvalWait = 30 * time.Second
	defer func() { approvalWait = saved }()

	session := fmt.Sprintf("motty-approval-test-%d", os.Getpid())
	script := t.TempDir() + "/fake_claude.py"
	os.WriteFile(script, []byte(fakeClaude), 0o644)
	if out, err := exec.Command(tmux, "new-session", "-d", "-s", session, "-x", "100", "-y", "30", python, script).CombinedOutput(); err != nil {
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
	screen := func() string {
		out, _ := exec.Command(tmux, "capture-pane", "-p", "-t", paneID).Output()
		return string(out)
	}
	waitFor(t, "fake dialog", func() bool { return dialogVisible(screen()) })

	request := `{"session_id":"claude-1","cwd":"/src/motty","hook_event_name":"PermissionRequest","model":"claude-opus-5-5","tool_name":"Bash","tool_input":{"command":"make build"}}`
	hookDone := make(chan string, 1)
	go func() {
		out, _ := runCLI(t, request, "hook", "claude")
		hookDone <- out
	}()
	agent := waitForAgent(t, session, func(a sessionAgent) bool { return a.Approval != nil && a.Approval.Answerable })
	if agent.Status != statusWaitingApproval || agent.Approval.Tool != "Bash" || agent.Approval.Detail != "make build" || agent.Model != "claude-opus-5-5" {
		t.Fatalf("waiting agent: %+v %+v", agent, agent.Approval)
	}

	out, code := runCLI(t, "", "answer", "--json", agent.Approval.ID, "allow")
	var report actionReport
	if code != 0 || json.Unmarshal([]byte(out), &report) != nil || !report.OK {
		t.Fatalf("answer (%d): %s", code, out)
	}
	select {
	case out := <-hookDone:
		var decision hookDecision
		if json.Unmarshal([]byte(out), &decision) != nil || decision.HookSpecificOutput.HookEventName != "PermissionRequest" || decision.HookSpecificOutput.Decision.Behavior != "allow" {
			t.Fatalf("hook output: %q", out)
		}
	case <-time.After(10 * time.Second):
		t.Fatal("hook did not take the answer")
	}
	agent = waitForAgent(t, session, func(a sessionAgent) bool { return a.Approval == nil })
	if agent.Status != statusWorking {
		t.Fatalf("after allow: %+v", agent)
	}
	if out, _ := runCLI(t, "", "answer", "--json", "nope", "deny"); !strings.Contains(out, `"ok": false`) {
		t.Fatalf("answer for an unknown request: %s", out)
	}

	// Answered in the terminal: the dialog goes away and the hook ends without a decision.
	go func() {
		out, _ := runCLI(t, strings.Replace(request, "make build", "make test", 1), "hook", "claude")
		hookDone <- out
	}()
	waitForAgent(t, session, func(a sessionAgent) bool { return a.Approval != nil && a.Approval.Detail == "make test" })
	exec.Command(tmux, "send-keys", "-t", paneID, "Enter").Run()
	select {
	case out := <-hookDone:
		if out != "" {
			t.Fatalf("hook printed a decision after a terminal answer: %q", out)
		}
	case <-time.After(15 * time.Second):
		t.Fatal("hook kept waiting after the terminal answered")
	}
	agent = waitForAgent(t, session, func(a sessionAgent) bool { return a.Approval == nil })
	if agent.Status != statusWorking || agent.Message != "Answered in the terminal" {
		t.Fatalf("after terminal answer: %+v", agent)
	}

	if out, _ := runCLI(t, "", "focus", "--json", "--pane", paneID); !strings.Contains(out, `"ok": true`) {
		t.Fatalf("focus: %s", out)
	}
	if out, _ := runCLI(t, "", "focus", "--json", "--pane", "%99999"); !strings.Contains(out, `"ok": false`) || !strings.Contains(out, "is gone") {
		t.Fatalf("focus on a missing pane: %s", out)
	}
}

func TestDialogVisible(t *testing.T) {
	claude := " Do you want to proceed?\n ❯ 1. Yes\n   2. Yes, and always allow access to /src from this project\n   3. Yes, and switch to auto mode\n   4. No\n esc to cancel\n"
	boxed := "│ ❯ 1. Yes                          │\n│   2. No, and tell Claude what to do differently (esc) │\n"
	for _, screen := range []string{claude, boxed} {
		if !dialogVisible(screen) {
			t.Errorf("dialog not seen in:\n%s", screen)
		}
	}
	for _, screen := range []string{"", "❯ 1. Yes, please\n", "> run the build\n  ⎿  Interrupted · What should Claude do instead?\n"} {
		if dialogVisible(screen) {
			t.Errorf("dialog seen in:\n%s", screen)
		}
	}
}

func waitFor(t *testing.T, what string, condition func() bool) {
	t.Helper()
	deadline := time.Now().Add(10 * time.Second)
	for !condition() {
		if time.Now().After(deadline) {
			t.Fatalf("timed out waiting for %s", what)
		}
		time.Sleep(100 * time.Millisecond)
	}
}

// waitForAgent polls `sessions --json` until the session's only agent matches.
func waitForAgent(t *testing.T, session string, match func(sessionAgent) bool) sessionAgent {
	t.Helper()
	var last string
	deadline := time.Now().Add(10 * time.Second)
	for time.Now().Before(deadline) {
		out, _ := runCLI(t, "", "sessions", "--json")
		last = out
		var report sessionsReport
		if json.Unmarshal([]byte(out), &report) == nil {
			for _, s := range report.Sessions {
				if s.Name == session && len(s.Agents) == 1 && match(s.Agents[0]) {
					return s.Agents[0]
				}
			}
		}
		time.Sleep(100 * time.Millisecond)
	}
	t.Fatalf("no matching agent in session %s:\n%s", session, last)
	return sessionAgent{}
}
