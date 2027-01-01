package main

import (
	"encoding/json"
	"os"
	"os/exec"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
	"time"
)

const fixture = "testdata/claude-transcript.jsonl"

// kinds lists "kind name|text" per item, for compact comparisons.
func kinds(items []ChatItem) []string {
	var out []string
	for _, item := range items {
		label := item.Kind
		switch item.Kind {
		case "tool_use":
			label += " " + item.Name
		case "tool_result":
			label += " " + item.ToolUseID
		default:
			label += " " + strings.SplitN(item.Text, "\n", 2)[0]
		}
		out = append(out, label)
	}
	return out
}

func byToolUse(items []ChatItem, kind, id string) ChatItem {
	for _, item := range items {
		if item.Kind == kind && item.ToolUseID == id {
			return item
		}
	}
	return ChatItem{}
}

func TestTranscriptNormalization(t *testing.T) {
	page, err := readTranscript(fixture, -1, -1, 200, false)
	if err != nil {
		t.Fatal(err)
	}
	want := []string{
		"user /model opus",
		"user Add a timeout to the sign-in request.",
		"assistant Let me look at **sign-in.ts** first.",
		"tool_use Read",
		"tool_result toolu_read",
		"tool_use Edit",
		"tool_result toolu_edit",
		"tool_use TodoWrite",
		"tool_result toolu_todo",
		"tool_use Bash",
		"tool_result toolu_bash",
		"tool_use Write",
		"tool_result toolu_write",
		"tool_use mcp__notes__search",
		"tool_result toolu_other",
		"marker Conversation compacted",
		"user It still hangs, see the screenshot.",
		"tool_use Bash",
		"tool_result toolu_push",
		"marker Interrupted",
		"assistant Understood, I won't push.",
		"tool_use Bash",
	}
	if got := kinds(page.Items); !reflect.DeepEqual(got, want) {
		t.Fatalf("items:\n%s\nwant:\n%s", strings.Join(got, "\n"), strings.Join(want, "\n"))
	}
	meta := page.Meta
	if meta.Title != "Sign-in timeout" || meta.Model != "claude-opus-5-5" || meta.Branch != "main" || meta.PermissionMode != "default" {
		t.Errorf("meta: %+v", meta)
	}
	items := page.Items
	if items[1].Text != "Add a timeout to the sign-in request.\nKeep it small." || items[1].ID != "u-1#0" || items[1].Time != "2026-12-31T10:00:03.000Z" {
		t.Errorf("prompt: %+v", items[1])
	}
	if read := byToolUse(items, "tool_use", "toolu_read"); read.Target != "src/sign-in.ts" {
		t.Errorf("read target relative to cwd: %+v", read)
	}
	if result := byToolUse(items, "tool_result", "toolu_read"); result.Summary != "Read 3 lines" || result.Output != "" {
		t.Errorf("read result: %+v", result)
	}
	edit := byToolUse(items, "tool_result", "toolu_edit")
	wantDiff := []string{" export async function signIn() {", "-  return fetch(url)", "+  return fetch(url, { signal: AbortSignal.timeout(10_000) })", " }"}
	if edit.Summary != "+1 −1" || !reflect.DeepEqual(edit.Diff, wantDiff) || edit.Output != "" {
		t.Errorf("edit result: %+v", edit)
	}
	if use := byToolUse(items, "tool_use", "toolu_edit"); len(use.Diff) != 2 || use.Diff[0] != "-  return fetch(url)" {
		t.Errorf("edit input diff: %+v", use.Diff)
	}
	todo := byToolUse(items, "tool_use", "toolu_todo")
	if !reflect.DeepEqual(todo.Todos, []chatTodo{{"Abort after 10 s", "completed"}, {"Run the auth tests", "in_progress"}}) {
		t.Errorf("todos: %+v", todo.Todos)
	}
	bash := byToolUse(items, "tool_use", "toolu_bash")
	if bash.Target != "npm test -- auth" || bash.Detail != "Run the auth tests" {
		t.Errorf("bash: %+v", bash)
	}
	if result := byToolUse(items, "tool_result", "toolu_bash"); result.Output != "PASS auth/sign-in.test.ts\nTests: 4 passed" || result.IsError {
		t.Errorf("bash result (text blocks): %+v", result)
	}
	if write := byToolUse(items, "tool_result", "toolu_write"); write.Summary != "Wrote 2 lines" {
		t.Errorf("write result: %+v", write)
	}
	if other := byToolUse(items, "tool_use", "toolu_other"); other.Target != "timeout" {
		t.Errorf("unknown tool shows its first string input: %+v", other)
	}
	if denied := byToolUse(items, "tool_result", "toolu_push"); denied.Summary != "Denied" || !denied.IsError || denied.Output != "" {
		t.Errorf("denied: %+v", denied)
	}
	if image := items[16]; image.Images != 1 {
		t.Errorf("image count: %+v", image)
	}
	if len(page.Unresolved) != 1 || page.Unresolved[0].ToolUseID != "toolu_open" {
		t.Errorf("unresolved: %+v", page.Unresolved)
	}
	// The last line has no newline yet: the cursor stops before it.
	data, _ := os.ReadFile(fixture)
	if want := int64(strings.LastIndexByte(string(data), '\n') + 1); page.End != want {
		t.Errorf("end %d, want %d", page.End, want)
	}
	for _, item := range items {
		if strings.Contains(item.Target+item.Output+item.Text, "rm -rf") {
			t.Errorf("api-request-blob leaked: %+v", item)
		}
		if strings.Contains(item.Text, "subagent") || strings.Contains(item.Text, "continued from") || strings.Contains(item.Text, "did not type") {
			t.Errorf("sidechain, summary or meta leaked: %+v", item)
		}
	}
}

func TestTranscriptThinking(t *testing.T) {
	page, err := readTranscript(fixture, -1, -1, 200, true)
	if err != nil {
		t.Fatal(err)
	}
	var thoughts []string
	for _, item := range page.Items {
		if item.Kind == "thinking" {
			thoughts = append(thoughts, item.Text)
		}
	}
	// The empty one (only a signature) is dropped.
	if !reflect.DeepEqual(thoughts, []string{"Look at the fetch call first."}) {
		t.Errorf("thinking: %q", thoughts)
	}
}

func TestTranscriptPaging(t *testing.T) {
	all, err := readTranscript(fixture, -1, -1, 200, false)
	if err != nil {
		t.Fatal(err)
	}
	tail, err := readTranscript(fixture, -1, -1, 3, false)
	if err != nil {
		t.Fatal(err)
	}
	// Cut at a line boundary: the last lines' items, at least the limit.
	if got := kinds(tail.Items); !reflect.DeepEqual(got, kinds(all.Items[len(all.Items)-3:])) {
		t.Errorf("tail: %v", got)
	}
	if tail.Start <= 0 || tail.End != all.End {
		t.Errorf("tail range %d-%d", tail.Start, tail.End)
	}
	earlier, err := readTranscript(fixture, -1, tail.Start, 200, false)
	if err != nil {
		t.Fatal(err)
	}
	joined := append(append([]ChatItem{}, earlier.Items...), tail.Items...)
	if !reflect.DeepEqual(kinds(joined), kinds(all.Items)) {
		t.Errorf("earlier + tail != all:\n%v", kinds(joined))
	}
	if earlier.Start != 0 {
		t.Errorf("earlier page should reach the start, got %d", earlier.Start)
	}

	// Appending lines: --after returns only them, a half-written line waits for its newline.
	dir := t.TempDir()
	path := filepath.Join(dir, "s.jsonl")
	data, _ := os.ReadFile(fixture)
	complete := data[:all.End]
	if err := os.WriteFile(path, complete, 0o600); err != nil {
		t.Fatal(err)
	}
	next := `{"type":"assistant","uuid":"a-new","timestamp":"2026-12-31T11:00:00Z","message":{"content":[{"type":"text","text":"New reply"}]}}` + "\n"
	f, _ := os.OpenFile(path, os.O_APPEND|os.O_WRONLY, 0o600)
	f.WriteString(next[:20])
	f.Close()
	page, err := readTranscript(path, all.End, -1, 200, false)
	if err != nil || len(page.Items) != 0 || page.End != all.End {
		t.Fatalf("half line: %v %+v", err, page)
	}
	f, _ = os.OpenFile(path, os.O_APPEND|os.O_WRONLY, 0o600)
	f.WriteString(next[20:])
	f.Close()
	page, err = readTranscript(path, all.End, -1, 200, false)
	if err != nil || len(page.Items) != 1 || page.Items[0].Text != "New reply" || page.End != all.End+int64(len(next)) {
		t.Fatalf("appended: %v %+v", err, page)
	}
	if _, err := readTranscript(path, page.End+100, -1, 200, false); err != errCursorPastEnd {
		t.Errorf("cursor past the end: %v", err)
	}
}

// writeClaudeStatus stores what the hooks would record for a Claude Code session in a pane.
func writeClaudeStatus(t *testing.T, home, session, pane, status, transcript string) {
	t.Helper()
	st := AgentStatus{
		Agent: "claude", AgentSession: session, Status: status, Category: "x", Cwd: "/home/dev/motty",
		Updated: time.Now().UTC().Format(time.RFC3339Nano), Tmux: Tmux{Session: "work", Window: "0", Pane: pane},
		TranscriptPath: transcript,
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

// noTmuxServer points tmux at an empty socket directory, so the recorded panes are used.
func noTmuxServer(t *testing.T) {
	dir, err := os.MkdirTemp("/tmp", "mh")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { os.RemoveAll(dir) })
	t.Setenv("TMUX_TMPDIR", dir)
}

func TestChatCommand(t *testing.T) {
	home := testHome(t)
	noTmuxServer(t)
	t.Setenv("CLAUDE_CONFIG_DIR", "")
	session := "0b7e2c1a-5d3f-4e8a-9c21-6f4d2b8a1e00"
	// No transcript_path recorded: found in the projects directory by session id.
	projects := filepath.Join(home, ".claude", "projects", "-home-dev-motty")
	os.MkdirAll(projects, 0o700)
	data, _ := os.ReadFile(fixture)
	os.WriteFile(filepath.Join(projects, session+".jsonl"), data, 0o600)
	writeClaudeStatus(t, home, session, "%5", statusWaitingApproval, "")

	out, code := runCLI(t, "", "chat", "--pane", "%5")
	if code != 0 {
		t.Fatalf("chat: %d %s", code, out)
	}
	var report chatReport
	if err := json.Unmarshal([]byte(out), &report); err != nil {
		t.Fatal(err, out)
	}
	if !report.Found || report.Title != "Sign-in timeout" || report.Project != "motty" || report.TmuxSession != "work" || report.Status != statusWaitingApproval {
		t.Errorf("report: %+v", report)
	}
	if report.Pending == nil || report.Pending.Name != "Bash" || report.Pending.Target != "bun test auth" {
		t.Errorf("pending: %+v", report.Pending)
	}
	if !strings.HasPrefix(report.Cursor, session+":") || report.Before != "" || len(report.Items) != 22 {
		t.Errorf("cursor %q before %q items %d", report.Cursor, report.Before, len(report.Items))
	}

	// Nothing new after the cursor; the pending prompt is still found in the tail.
	out, _ = runCLI(t, "", "chat", "--tmux-session", "work", "--after", report.Cursor)
	var next chatReport
	json.Unmarshal([]byte(out), &next)
	if len(next.Items) != 0 || next.Reset || next.Cursor != report.Cursor || next.Pending == nil {
		t.Errorf("after: %s", out)
	}
	// A cursor of another session (e.g. after /clear) starts over.
	out, _ = runCLI(t, "", "chat", "--pane", "%5", "--after", "other-session:10")
	json.Unmarshal([]byte(out), &next)
	if !next.Reset || len(next.Items) != 22 {
		t.Errorf("reset: %+v", next)
	}

	out, _ = runCLI(t, "", "chat", "--pane", "%9")
	json.Unmarshal([]byte(out), &next)
	if next.Found || next.Reason == "" {
		t.Errorf("unknown pane: %s", out)
	}
	if _, code := runCLI(t, "", "chat", "--pane", "5;rm"); code == 0 {
		t.Error("invalid pane id accepted")
	}
}

func TestFindApproval(t *testing.T) {
	prompt := ` Bash command
 date > stamp.txt
 Do you want to proceed?
 ❯ 1. Yes
   2. Yes, and always allow access to /work from this project
   3. Yes, and switch to auto mode · auto mode handles these prompts for you
   4. No
 tab to amend · ctrl+x r to report unwanted prompt · esc to cancel`
	if key := findApproval(prompt); key != "1" {
		t.Errorf("key %q", key)
	}
	if key := findApproval("❯ 1. Yes, I want this\n just some list\n"); key != "" {
		t.Errorf("no No option, no prompt: %q", key)
	}
	if key := findApproval("❯ \n  ⏸ manual mode on"); key != "" {
		t.Errorf("idle screen: %q", key)
	}
}

// TestSendAndKeysInTmux types into a pane that runs cat, on a private tmux server.
func TestSendAndKeysInTmux(t *testing.T) {
	tmux, err := exec.LookPath("tmux")
	if err != nil {
		t.Skip("tmux not installed")
	}
	home := testHome(t)
	noTmuxServer(t)
	out := filepath.Join(t.TempDir(), "typed.txt")
	if b, err := exec.Command(tmux, "new-session", "-d", "-s", "chat", "-x", "80", "-y", "24", "cat > "+out).CombinedOutput(); err != nil {
		t.Fatalf("tmux: %v %s", err, b)
	}
	defer exec.Command(tmux, "kill-server").Run()
	pane, err := exec.Command(tmux, "display-message", "-p", "-t", "chat", "#{pane_id}").Output()
	if err != nil {
		t.Fatal(err)
	}
	id := strings.TrimSpace(string(pane))

	if o, code := runCLI(t, "it's \"quoted\" $HOME\n", "send", "--pane", id); code != 0 {
		t.Fatalf("send: %s", o)
	}
	if o, code := runCLI(t, "first line\nsecond line\n", "send", "--pane", id); code != 0 {
		t.Fatalf("send multi-line: %s", o)
	}
	want := "it's \"quoted\" $HOME\nfirst line\nsecond line\n"
	deadline := time.Now().Add(5 * time.Second)
	var got []byte
	for time.Now().Before(deadline) {
		got, _ = os.ReadFile(out)
		if string(got) == want {
			break
		}
		time.Sleep(100 * time.Millisecond)
	}
	if string(got) != want {
		t.Fatalf("typed %q, want %q", got, want)
	}
	if o, code := runCLI(t, "", "keys", "--pane", id, "C-x"); code == 0 {
		t.Errorf("key outside the whitelist accepted: %s", o)
	}
	if o, code := runCLI(t, "", "approve", "--pane", id, "yes"); code == 0 || !strings.Contains(o, "no permission prompt") {
		t.Errorf("approve without a prompt: %d %s", code, o)
	}
	// A PermissionRequest hook waiting for the phone gets the decision instead of the screen.
	writeClaudeStatus(t, home, "claude-9", id, statusWaitingApproval, "")
	store := filepath.Join(home, ".local", "state", "motty-host")
	statusFile := filepath.Join(store, "agents", "claude-claude-9.json")
	data, _ := os.ReadFile(statusFile)
	var st AgentStatus
	json.Unmarshal(data, &st)
	st.Approval = &Approval{ID: "req-1", Tool: "Bash", Detail: "git push"}
	data, _ = json.Marshal(st)
	os.WriteFile(statusFile, data, 0o600)
	os.MkdirAll(filepath.Join(store, "approvals"), 0o700)
	waiterPath := filepath.Join(store, "approvals", "req-1.json")
	data, _ = json.Marshal(waiter{Pid: os.Getpid(), Agent: "claude", Pane: id})
	os.WriteFile(waiterPath, data, 0o600)
	taken := make(chan string, 1)
	go func() {
		decisionPath := filepath.Join(store, "approvals", "req-1.decision")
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
	if o, code := runCLI(t, "", "approve", "--pane", id, "no"); code != 0 {
		t.Errorf("approve with a waiting hook: %s", o)
	}
	if decision := <-taken; decision != decisionDeny {
		t.Errorf("hook got %q, want deny", decision)
	}
	if o, code := runCLI(t, "\x1b[2~\n", "send", "--pane", id); code == 0 {
		t.Errorf("escape sequence sent: %s", o)
	}
	// Ctrl+C ends cat, and with it the session.
	if o, code := runCLI(t, "", "keys", "--pane", id, "C-c"); code != 0 {
		t.Fatalf("keys: %s", o)
	}
	deadline = time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) && exec.Command(tmux, "has-session", "-t", "chat").Run() == nil {
		time.Sleep(100 * time.Millisecond)
	}
	if exec.Command(tmux, "has-session", "-t", "chat").Run() == nil {
		t.Error("C-c did not reach the pane")
	}
}

// Prompts sent in a row before Claude answers stay separate messages, as in Claude Code: one item
// per user entry, one per text block of an entry, and one per prompt delivered mid-turn.
func TestTranscriptKeepsPromptsSeparate(t *testing.T) {
	lines := []string{
		`{"type":"user","uuid":"u1","timestamp":"2026-12-31T10:00:00Z","message":{"role":"user","content":"first"}}`,
		`{"type":"user","uuid":"u2","timestamp":"2026-12-31T10:00:01Z","message":{"role":"user","content":"second"}}`,
		`{"type":"user","uuid":"u3","timestamp":"2026-12-31T10:00:02Z","message":{"role":"user","content":[{"type":"text","text":"third"},{"type":"text","text":"fourth"}]}}`,
		`{"type":"assistant","uuid":"a1","timestamp":"2026-12-31T10:00:03Z","message":{"id":"m1","model":"claude-opus-5-5","content":[{"type":"text","text":"On it."}]}}`,
		`{"type":"attachment","uuid":"q1","timestamp":"2026-12-31T10:00:04Z","attachment":{"type":"queued_command","prompt":"fifth","commandMode":"prompt"}}`,
		`{"type":"attachment","uuid":"q2","timestamp":"2026-12-31T10:00:05Z","attachment":{"type":"queued_command","prompt":"sixth","commandMode":"prompt"}}`,
		`{"type":"attachment","uuid":"q3","timestamp":"2026-12-31T10:00:06Z","attachment":{"type":"queued_command","prompt":"<task-notification>\nnot typed</task-notification>","commandMode":"prompt"}}`,
	}
	path := filepath.Join(t.TempDir(), "session.jsonl")
	if err := os.WriteFile(path, []byte(strings.Join(lines, "\n")+"\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	page, err := readTranscript(path, -1, -1, 200, false)
	if err != nil {
		t.Fatal(err)
	}
	want := []string{"user first", "user second", "user third", "user fourth", "assistant On it.", "user fifth", "user sixth"}
	if got := kinds(page.Items); !reflect.DeepEqual(got, want) {
		t.Fatalf("items:\n%s\nwant:\n%s", strings.Join(got, "\n"), strings.Join(want, "\n"))
	}
	ids := map[string]bool{}
	for _, item := range page.Items {
		if ids[item.ID] {
			t.Errorf("duplicate id %q", item.ID)
		}
		ids[item.ID] = true
	}
}

// Claude Code 2.1.352 with two pasted images and an uploaded file: one prompt whose text has the
// [Image #n] chips and the file's path, two image blocks, and a companion line marked isMeta that
// must not show up as a second prompt.
func TestTranscriptPromptWithAttachments(t *testing.T) {
	uploaded := "/home/dev/.cache/motty/uploads/2027-01-01/de43a7ea/notes.txt"
	lines := []string{
		`{"type":"user","uuid":"u1","timestamp":"2027-01-01T15:52:24.000Z","message":{"role":"user","content":[` +
			`{"type":"text","text":"[Image #3] [Image #4] ` + uploaded + ` reply with only the word ok"},` +
			`{"type":"image","source":{"type":"base64","media_type":"image/jpeg","data":"/9j/4AAQ"}},` +
			`{"type":"image","source":{"type":"base64","media_type":"image/png","data":"iVBORw0K"}}]}}`,
		`{"type":"user","uuid":"m1","isMeta":true,"turnCompanion":true,"timestamp":"2027-01-01T15:52:24.100Z","message":{"role":"user","content":[` +
			`{"type":"text","text":"[Image: source: /home/dev/.cache/motty/uploads/2027-01-01/8ebf5b1e/IMG_0001.jpg]"},` +
			`{"type":"text","text":"[Image: source: /home/dev/.cache/motty/uploads/2027-01-01/6aab46a9/red.png]"}]}}`,
		`{"type":"assistant","uuid":"a1","timestamp":"2027-01-01T15:52:28Z","message":{"id":"m1","model":"claude-opus-5-5","content":[{"type":"text","text":"ok"}]}}`,
	}
	path := filepath.Join(t.TempDir(), "session.jsonl")
	if err := os.WriteFile(path, []byte(strings.Join(lines, "\n")+"\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	page, err := readTranscript(path, -1, -1, 200, false)
	if err != nil {
		t.Fatal(err)
	}
	want := []string{"user [Image #3] [Image #4] " + uploaded + " reply with only the word ok", "assistant ok"}
	if got := kinds(page.Items); !reflect.DeepEqual(got, want) {
		t.Fatalf("items:\n%s\nwant:\n%s", strings.Join(got, "\n"), strings.Join(want, "\n"))
	}
	if page.Items[0].Images != 2 {
		t.Errorf("images: %d, want 2", page.Items[0].Images)
	}
}
