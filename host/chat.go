package main

import (
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"time"
)

// Chat View: `chat` pages a Claude Code session's transcript as normalized JSON, `send` types a
// prompt into its pane, `keys` sends single keys and `approve` answers a permission prompt. The app
// runs them over SSH; all of them talk to the default tmux server, like `sessions`.

type chatPending struct {
	ToolUseID string `json:"tool_use_id"`
	Name      string `json:"name"`
	Target    string `json:"target,omitempty"`
	Detail    string `json:"detail,omitempty"`
}

type chatReport struct {
	Version int    `json:"version"`
	Host    string `json:"host"`
	// Found is false when no Claude Code session is known for the pane or tmux session; Reason
	// says why and nothing else is set.
	Found          bool         `json:"found"`
	Reason         string       `json:"reason,omitempty"`
	Agent          string       `json:"agent,omitempty"`
	AgentSession   string       `json:"agent_session,omitempty"`
	TmuxSession    string       `json:"tmux_session,omitempty"`
	Pane           string       `json:"pane,omitempty"`
	Cwd            string       `json:"cwd,omitempty"`
	Project        string       `json:"project,omitempty"`
	Title          string       `json:"title,omitempty"`
	Model          string       `json:"model,omitempty"`
	Branch         string       `json:"branch,omitempty"`
	PermissionMode string       `json:"permission_mode,omitempty"`
	Status         string       `json:"status,omitempty"`
	StatusMessage  string       `json:"status_message,omitempty"`
	Updated        string       `json:"updated,omitempty"`
	Pending        *chatPending `json:"pending"`
	// Reset tells the app to drop what it has: the cursor belonged to another session or file.
	Reset bool `json:"reset"`
	// Cursor continues with --after, Before with --before (empty when nothing is earlier).
	Cursor string     `json:"cursor,omitempty"`
	Before string     `json:"before,omitempty"`
	Items  []ChatItem `json:"items"`
}

func (a *app) chat(args []string) error {
	fs := a.flags("chat")
	fs.Bool("json", true, "print JSON (always on)")
	paneID := fs.String("pane", "", "tmux pane id of the agent, e.g. %3")
	sessionName := fs.String("tmux-session", "", "tmux session the agent runs in (when the pane is not known)")
	after := fs.String("after", "", "cursor from an earlier reply: only what came after it")
	before := fs.String("before", "", "\"before\" from an earlier reply: the page before it")
	limit := fs.Int("limit", defaultChatSize, "items in the first page or an earlier page")
	thinking := fs.Bool("thinking", false, "include thinking blocks")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if (*paneID == "") == (*sessionName == "") {
		return errors.New("usage: motty-host chat (--pane ID | --tmux-session NAME) [--after CURSOR | --before CURSOR]")
	}
	if *paneID != "" && !validPane(*paneID) {
		return fmt.Errorf("invalid pane id %q", *paneID)
	}
	report := chatReport{Version: jsonVersion, Host: hostname(), Items: []ChatItem{}}
	status, where, err := a.findClaude(*paneID, *sessionName)
	if err != nil {
		return err
	}
	if status == nil {
		report.Reason = "No Claude Code session found here. motty sees Claude Code after its first prompt in tmux, with the motty-host hooks installed."
		return a.printJSON(report)
	}
	path := a.transcriptPath(status)
	if path == "" {
		report.Reason = "Claude Code's transcript for this session was not found."
		return a.printJSON(report)
	}
	report.Found = true
	report.Agent = status.Agent
	report.AgentSession = status.AgentSession
	report.TmuxSession = where.Session
	report.Pane = where.Pane
	report.Cwd = status.Cwd
	if status.Cwd != "" {
		report.Project = filepath.Base(status.Cwd)
	}
	report.Status = status.Status
	report.StatusMessage = status.Message
	report.Updated = status.Updated

	afterOffset, beforeOffset := int64(-1), int64(-1)
	if *after != "" {
		if session, offset, ok := parseCursor(*after); ok && session == status.AgentSession {
			afterOffset = offset
		} else {
			report.Reset = true
		}
	} else if *before != "" {
		if session, offset, ok := parseCursor(*before); ok && session == status.AgentSession {
			beforeOffset = offset
		} else {
			report.Reset = true
		}
	}
	page, err := readTranscript(path, afterOffset, beforeOffset, *limit, *thinking)
	if errors.Is(err, errCursorPastEnd) {
		// The file was replaced or cut: start over with the tail.
		report.Reset = true
		afterOffset = -1
		page, err = readTranscript(path, -1, -1, *limit, *thinking)
	}
	if err != nil {
		return err
	}
	if page.Items != nil {
		report.Items = page.Items
	}
	report.Title = page.Meta.Title
	report.Model = page.Meta.Model
	report.Branch = page.Meta.Branch
	report.PermissionMode = page.Meta.PermissionMode
	if beforeOffset < 0 {
		report.Cursor = formatCursor(status.AgentSession, page.End)
	}
	if afterOffset < 0 && page.Start > 0 {
		report.Before = formatCursor(status.AgentSession, page.Start)
	}
	// The status stays "waiting_approval" until the next prompt or Stop, so a prompt counts as
	// pending only while its tool call has no result. Pages after a cursor may not hold the call;
	// read the tail for it then.
	if status.Status == statusWaitingApproval {
		open := page.Unresolved
		if afterOffset >= 0 || beforeOffset >= 0 {
			if tail, err := readTranscript(path, -1, -1, *limit, false); err == nil {
				open = tail.Unresolved
			}
		}
		if len(open) > 0 {
			last := open[len(open)-1]
			report.Pending = &chatPending{ToolUseID: last.ToolUseID, Name: last.Name, Target: last.Target, Detail: last.Detail}
		}
	}
	return a.printJSON(report)
}

func formatCursor(session string, offset int64) string {
	return session + ":" + strconv.FormatInt(offset, 10)
}

func parseCursor(cursor string) (string, int64, bool) {
	i := strings.LastIndexByte(cursor, ':')
	if i < 0 {
		return "", 0, false
	}
	offset, err := strconv.ParseInt(cursor[i+1:], 10, 64)
	if err != nil || offset < 0 {
		return "", 0, false
	}
	return cursor[:i], offset, true
}

var paneIDPattern = regexp.MustCompile(`^%[0-9]+$`)

func validPane(id string) bool { return paneIDPattern.MatchString(id) }

// defaultTmux is the tmux server a fresh `tmux attach` would use, not $TMUX's.
func (a *app) defaultTmux() *tmuxClient {
	return findTmux(newEnv(a.env.home, func(key string) string {
		if key == "TMUX" {
			return ""
		}
		return a.env.getenv(key)
	}))
}

// findClaude returns the newest Claude Code status for a pane, or for any pane of a tmux session,
// and where that pane is now. Without tmux the recorded place is used.
func (a *app) findClaude(paneID, sessionName string) (*AgentStatus, Tmux, error) {
	statuses, err := a.store().statuses()
	if err != nil {
		return nil, Tmux{}, err
	}
	sort.Slice(statuses, func(i, j int) bool { return statuses[i].Updated > statuses[j].Updated })
	current := map[string]pane{}
	if t := a.defaultTmux(); t != nil {
		for _, p := range t.panes() {
			current[p.Pane] = p
		}
	}
	for i := range statuses {
		st := &statuses[i]
		if st.Agent != "claude" {
			continue
		}
		where := st.Tmux
		if p, ok := current[st.Tmux.Pane]; ok {
			where = p.Tmux
		} else if len(current) > 0 {
			// The pane is gone, so is the agent.
			continue
		}
		if paneID != "" && where.Pane == paneID || sessionName != "" && where.Session == sessionName {
			return st, where, nil
		}
	}
	return nil, Tmux{}, nil
}

// transcriptPath is the transcript a hook reported, or the session's file in Claude Code's
// projects directory (for statuses recorded before motty-host stored the path).
func (a *app) transcriptPath(status *AgentStatus) string {
	if status.TranscriptPath != "" {
		if info, err := os.Stat(status.TranscriptPath); err == nil && info.Mode().IsRegular() {
			return status.TranscriptPath
		}
	}
	if status.AgentSession == "" || strings.ContainsAny(status.AgentSession, `/\*?[`) {
		return ""
	}
	base := orDefault(a.env.getenv("CLAUDE_CONFIG_DIR"), filepath.Join(a.env.home, ".claude"))
	matches, _ := filepath.Glob(filepath.Join(base, "projects", "*", status.AgentSession+".jsonl"))
	if len(matches) == 0 {
		return ""
	}
	return matches[0]
}

// --- send / keys / approve ---

// paneTmux checks that the pane exists on the default server.
func (a *app) paneTmux(paneID string) (*tmuxClient, error) {
	if !validPane(paneID) {
		return nil, fmt.Errorf("invalid pane id %q", paneID)
	}
	t := a.defaultTmux()
	if t == nil {
		return nil, errors.New("tmux not found")
	}
	if _, ok := t.paneByID(paneID); !ok {
		return nil, fmt.Errorf("pane %s is gone", paneID)
	}
	return t, nil
}

// How long Claude Code needs between pasted text and Enter: right after a paste it takes Enter as
// part of the text.
const enterDelay = 200 * time.Millisecond

const maxSendBytes = 256 << 10

func (a *app) send(args []string) error {
	fs := a.flags("send")
	paneID := fs.String("pane", "", "tmux pane id, e.g. %3")
	noEnter := fs.Bool("no-enter", false, "type the text without pressing Enter")
	if err := fs.Parse(args); err != nil {
		return err
	}
	t, err := a.paneTmux(*paneID)
	if err != nil {
		return err
	}
	data, err := io.ReadAll(io.LimitReader(a.stdin, maxSendBytes+1))
	if err != nil {
		return err
	}
	if len(data) > maxSendBytes {
		return errors.New("text too long")
	}
	text := strings.TrimRight(strings.ReplaceAll(string(data), "\r\n", "\n"), "\n")
	if strings.TrimSpace(text) == "" {
		return errors.New("nothing to send: the text comes on stdin")
	}
	if strings.ContainsAny(text, "\x00\x1b") {
		return errors.New("the text has control characters")
	}
	if strings.Contains(text, "\n") {
		// Bracketed paste (if the pane asked for it), so the lines arrive as one prompt.
		buffer := "motty-send-" + strconv.Itoa(os.Getpid())
		if _, err := t.runInput(text, "load-buffer", "-b", buffer, "-"); err != nil {
			return fmt.Errorf("tmux load-buffer: %w", err)
		}
		if _, err := t.run("paste-buffer", "-p", "-d", "-b", buffer, "-t", *paneID); err != nil {
			return fmt.Errorf("tmux paste-buffer: %w", err)
		}
	} else if _, err := t.run("send-keys", "-t", *paneID, "-l", "--", text); err != nil {
		return fmt.Errorf("tmux send-keys: %w", err)
	}
	if *noEnter {
		return nil
	}
	time.Sleep(enterDelay)
	if _, err := t.run("send-keys", "-t", *paneID, "Enter"); err != nil {
		return fmt.Errorf("tmux send-keys: %w", err)
	}
	return nil
}

// allowedKeys are the tmux key names `keys` sends: what Chat View's quick actions need.
var allowedKeys = map[string]bool{
	"Escape": true, "Enter": true, "Tab": true, "BTab": true, "Space": true, "BSpace": true,
	"Up": true, "Down": true, "Left": true, "Right": true, "C-c": true,
	"1": true, "2": true, "3": true, "4": true, "5": true, "6": true, "7": true, "8": true, "9": true,
}

func (a *app) keys(args []string) error {
	fs := a.flags("keys")
	paneID := fs.String("pane", "", "tmux pane id, e.g. %3")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() == 0 {
		return errors.New("usage: motty-host keys --pane ID KEY...")
	}
	for _, key := range fs.Args() {
		if !allowedKeys[key] {
			return fmt.Errorf("key %q is not allowed", key)
		}
	}
	t, err := a.paneTmux(*paneID)
	if err != nil {
		return err
	}
	if _, err := t.run(append([]string{"send-keys", "-t", *paneID}, fs.Args()...)...); err != nil {
		return fmt.Errorf("tmux send-keys: %w", err)
	}
	return nil
}

// promptOption matches an option line of Claude Code's permission prompt, e.g. "❯ 1. Yes" or
// "  3. No, and tell Claude what to do differently (esc)".
var promptOption = regexp.MustCompile(`^\s*(?:[❯›>]\s*)?([1-9])\.\s+(Yes|No)\b`)

// findApproval returns the key of the prompt's first "Yes" option, or "" if the screen shows no
// permission prompt (both a Yes and a No option).
func findApproval(screen string) string {
	yes, no := "", false
	for _, line := range strings.Split(screen, "\n") {
		m := promptOption.FindStringSubmatch(line)
		if m == nil {
			continue
		}
		if m[2] == "Yes" && yes == "" {
			yes = m[1]
		}
		if m[2] == "No" {
			no = true
		}
	}
	if !no {
		return ""
	}
	return yes
}

var errNoPrompt = errors.New("no permission prompt on the pane's screen; answer it in the terminal")

func (a *app) approve(args []string) error {
	fs := a.flags("approve")
	paneID := fs.String("pane", "", "tmux pane id, e.g. %3")
	if err := fs.Parse(args); err != nil {
		return err
	}
	answer := fs.Arg(0)
	if fs.NArg() != 1 || answer != "yes" && answer != "no" {
		return errors.New("usage: motty-host approve --pane ID (yes | no)")
	}
	t, err := a.paneTmux(*paneID)
	if err != nil {
		return err
	}
	// A PermissionRequest hook waiting for the phone takes the decision as from `answer`.
	if status, _, err := a.findClaude(*paneID, ""); err == nil && status != nil && status.Approval != nil &&
		a.store().liveWaiter(status.Approval.ID) != nil {
		decision := decisionAllow
		if answer == "no" {
			decision = decisionDeny
		}
		return a.deliver(status.Approval.ID, decision)
	}
	screen, err := t.run("capture-pane", "-p", "-t", *paneID)
	if err != nil {
		return fmt.Errorf("tmux capture-pane: %w", err)
	}
	key := findApproval(screen)
	if key == "" {
		return errNoPrompt
	}
	if answer == "no" {
		// The prompt's own hint: Esc declines and lets the user tell Claude what to do instead.
		key = "Escape"
	}
	if _, err := t.run("send-keys", "-t", *paneID, key); err != nil {
		return fmt.Errorf("tmux send-keys: %w", err)
	}
	return nil
}

// runInput runs tmux with stdin, e.g. `load-buffer -`.
func (t *tmuxClient) runInput(stdin string, args ...string) (string, error) {
	if t.socket != "" {
		args = append([]string{"-S", t.socket}, args...)
	}
	cmd := exec.Command(t.bin, args...)
	cmd.Stdin = strings.NewReader(stdin)
	out, err := cmd.Output()
	return strings.TrimRight(string(out), "\n"), err
}
