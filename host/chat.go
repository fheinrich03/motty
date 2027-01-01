package main

import (
	"errors"
	"flag"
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
// runs them over SSH. Panes are tmux panes on the default tmux server, like in `sessions`, or with
// --herdr panes of that herdr session.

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
	Found        bool   `json:"found"`
	Reason       string `json:"reason,omitempty"`
	Agent        string `json:"agent,omitempty"`
	AgentSession string `json:"agent_session,omitempty"`
	TmuxSession  string `json:"tmux_session,omitempty"`
	// Herdr is where the agent runs when it runs in herdr; Pane is then herdr's pane id.
	Herdr          *Herdr       `json:"herdr,omitempty"`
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
	paneID := fs.String("pane", "", "tmux pane id of the agent, e.g. %3, or with --herdr a herdr pane id, e.g. w1:p3")
	sessionName := fs.String("tmux-session", "", "tmux session the agent runs in (when the pane is not known)")
	herdrSession := fs.String("herdr", "", "herdr session the agent runs in; without --pane its focused Claude Code, else the newest")
	after := fs.String("after", "", "cursor from an earlier reply: only what came after it")
	before := fs.String("before", "", "\"before\" from an earlier reply: the page before it")
	limit := fs.Int("limit", defaultChatSize, "items in the first page or an earlier page")
	thinking := fs.Bool("thinking", false, "include thinking blocks")
	if err := fs.Parse(args); err != nil {
		return err
	}
	report := chatReport{Version: jsonVersion, Host: hostname(), Items: []ChatItem{}}
	var status *AgentStatus
	if *herdrSession != "" {
		if *sessionName != "" {
			return errors.New(chatUsage)
		}
		if err := checkHerdrPane(*herdrSession, *paneID, false); err != nil {
			return err
		}
		found, place, err := a.findHerdrClaude(*herdrSession, *paneID)
		if err != nil {
			return err
		}
		if found != nil {
			status, report.Herdr, report.Pane = found, &place, place.Pane
		}
	} else {
		if (*paneID == "") == (*sessionName == "") {
			return errors.New(chatUsage)
		}
		if *paneID != "" && !validPane(*paneID) {
			return fmt.Errorf("invalid pane id %q", *paneID)
		}
		found, where, err := a.findClaude(*paneID, *sessionName)
		if err != nil {
			return err
		}
		if found != nil {
			status, report.TmuxSession, report.Pane = found, where.Session, where.Pane
		}
	}
	if status == nil {
		report.Reason = "No Claude Code session found here. motty sees Claude Code after its first prompt in tmux or herdr, with the motty-host hooks installed."
		return a.printJSON(report)
	}
	path := a.transcriptPath(status)
	if path == "" {
		report.TmuxSession, report.Herdr, report.Pane = "", nil, ""
		report.Reason = "Claude Code's transcript for this session was not found."
		return a.printJSON(report)
	}
	report.Found = true
	report.Agent = status.Agent
	report.AgentSession = status.AgentSession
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

const chatUsage = "usage: motty-host chat (--pane ID | --tmux-session NAME | --herdr SESSION [--pane ID]) [--after CURSOR | --before CURSOR]"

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

// findHerdrClaude returns the Claude Code status for a pane of a herdr session, or without a pane
// the one whose pane has herdr's focus (what an attached client shows), else the newest, and where
// that pane is now. If herdr cannot be asked, the recorded place is used. A pane that only herdr
// knows as Claude Code counts too (see withObservedClaude).
func (a *app) findHerdrClaude(session, paneID string) (*AgentStatus, Herdr, error) {
	statuses, err := a.store().statuses()
	if err != nil {
		return nil, Herdr{}, err
	}
	sort.Slice(statuses, func(i, j int) bool { return statuses[i].Updated > statuses[j].Updated })
	current := map[string]herdrPaneInfo{}
	if h := findHerdr(a.env); h != nil {
		if panes, err := h.panes(session); err == nil {
			for _, p := range panes {
				current[p.PaneID] = p
			}
			statuses = a.withObservedClaude(session, panes, statuses)
		}
	}
	var found *AgentStatus
	var place Herdr
	seen := map[string]bool{}
	for i := range statuses {
		st := &statuses[i]
		if st.Agent != "claude" || st.Herdr == nil || st.Herdr.Session != session || seen[st.Herdr.Pane] {
			continue
		}
		// The newest status of a pane is its agent; an older one there has exited.
		seen[st.Herdr.Pane] = true
		where := *st.Herdr
		now, ok := current[st.Herdr.Pane]
		if ok {
			where.Workspace, where.Tab = now.WorkspaceID, now.TabID
		} else if len(current) > 0 {
			// The pane is gone, so is the agent.
			continue
		}
		if paneID != "" {
			if where.Pane == paneID {
				return st, where, nil
			}
			continue
		}
		if now.Focused {
			return st, where, nil
		}
		if found == nil {
			found, place = st, where
		}
	}
	return found, place, nil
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

// paneInput is the pane `send`, `keys` and `approve` type into: a tmux pane or a herdr pane.
type paneInput interface {
	// paste types text without Enter: one line literally, several as one bracketed paste if the
	// pane asked for that, so the lines arrive as one prompt.
	paste(text string) error
	// pasteBracketed pastes text as a paste even when it is one line: Claude Code turns a pasted
	// path to an image into an attachment, and takes a typed one as plain text.
	pasteBracketed(text string) error
	// keys sends keys by their tmux names, as in allowedKeys.
	keys(names ...string) error
	// screen is the pane's visible screen as plain text.
	screen() (string, error)
}

type tmuxInput struct {
	t    *tmuxClient
	pane string
}

func (p tmuxInput) paste(text string) error {
	if !strings.Contains(text, "\n") {
		if _, err := p.t.run("send-keys", "-t", p.pane, "-l", "--", text); err != nil {
			return fmt.Errorf("tmux send-keys: %w", err)
		}
		return nil
	}
	return p.pasteBracketed(text)
}

func (p tmuxInput) pasteBracketed(text string) error {
	buffer := "motty-send-" + strconv.Itoa(os.Getpid())
	if _, err := p.t.runInput(text, "load-buffer", "-b", buffer, "-"); err != nil {
		return fmt.Errorf("tmux load-buffer: %w", err)
	}
	if _, err := p.t.run("paste-buffer", "-p", "-d", "-b", buffer, "-t", p.pane); err != nil {
		return fmt.Errorf("tmux paste-buffer: %w", err)
	}
	return nil
}

func (p tmuxInput) keys(names ...string) error {
	if _, err := p.t.run(append([]string{"send-keys", "-t", p.pane}, names...)...); err != nil {
		return fmt.Errorf("tmux send-keys: %w", err)
	}
	return nil
}

func (p tmuxInput) screen() (string, error) {
	screen, err := p.t.capture(p.pane)
	if err != nil {
		return "", fmt.Errorf("tmux capture-pane: %w", err)
	}
	return screen, nil
}

type herdrInput struct {
	h       *herdrClient
	session string
	pane    string
}

// herdrKeys are herdr's names (config::parse_key_combo in herdr 0.9.5) for the tmux names in
// allowedKeys. herdr encodes them the way the pane's program asked for, like tmux.
var herdrKeys = map[string]string{
	"Escape": "esc", "Enter": "enter", "Tab": "tab", "BTab": "shift+tab", "Space": "space", "BSpace": "backspace",
	"Up": "up", "Down": "down", "Left": "left", "Right": "right", "C-c": "ctrl+c",
	"1": "1", "2": "2", "3": "3", "4": "4", "5": "5", "6": "6", "7": "7", "8": "8", "9": "9",
}

func (p herdrInput) paste(text string) error {
	if !strings.Contains(text, "\n") {
		// The bytes as they are, like tmux's send-keys -l.
		return p.h.request(p.session, "pane.send_text", map[string]string{"pane_id": p.pane, "text": text})
	}
	return p.pasteBracketed(text)
}

func (p herdrInput) pasteBracketed(text string) error {
	// herdr wraps the text in a bracketed paste when the pane turned that mode on.
	return p.h.request(p.session, "pane.send_input", map[string]string{"pane_id": p.pane, "text": text})
}

func (p herdrInput) keys(names ...string) error {
	keys := make([]string, len(names))
	for i, name := range names {
		key, ok := herdrKeys[name]
		if !ok {
			return fmt.Errorf("key %q is not allowed", name)
		}
		keys[i] = key
	}
	return p.h.request(p.session, "pane.send_keys", map[string]any{"pane_id": p.pane, "keys": keys})
}

func (p herdrInput) screen() (string, error) { return p.h.readPane(p.session, p.pane) }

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

// checkHerdrPane validates a herdr session and pane id from the app before anything runs.
func checkHerdrPane(session, paneID string, paneRequired bool) error {
	if !validHerdrSession(session) {
		return fmt.Errorf("invalid herdr session %q", session)
	}
	if paneID == "" && paneRequired {
		return errors.New("--herdr needs --pane with a herdr pane id, e.g. w1:p3")
	}
	if paneID != "" && !validHerdrID(paneID) {
		return fmt.Errorf("invalid herdr pane id %q", paneID)
	}
	return nil
}

// paneFlags adds --pane and --herdr to a command that types into one pane.
func paneFlags(fs *flag.FlagSet) (paneID, herdrSession *string) {
	paneID = fs.String("pane", "", "tmux pane id, e.g. %3, or with --herdr a herdr pane id, e.g. w1:p3")
	herdrSession = fs.String("herdr", "", "herdr session of the pane")
	return paneID, herdrSession
}

// paneInput finds the pane to type into: herdr's pane if herdrSession is set (herdr refuses a
// pane that is gone), else the tmux pane, which must exist.
func (a *app) paneInput(paneID, herdrSession string) (paneInput, error) {
	if herdrSession == "" {
		t, err := a.paneTmux(paneID)
		if err != nil {
			return nil, err
		}
		return tmuxInput{t: t, pane: paneID}, nil
	}
	if err := checkHerdrPane(herdrSession, paneID, true); err != nil {
		return nil, err
	}
	h := findHerdr(a.env)
	if h == nil {
		return nil, errors.New("herdr not found")
	}
	return herdrInput{h: h, session: herdrSession, pane: paneID}, nil
}

// How long Claude Code needs between pasted text and Enter: right after a paste it takes Enter as
// part of the text.
const enterDelay = 200 * time.Millisecond

const maxSendBytes = 256 << 10

// attachDelay is how long Claude Code needs to turn a pasted image path into its [Image #n] chip
// before the next paste lands behind it.
const attachDelay = 300 * time.Millisecond

// imageExtensions are the files Claude Code takes as images when their path is pasted.
var imageExtensions = map[string]bool{".png": true, ".jpg": true, ".jpeg": true, ".gif": true, ".webp": true}

// attachments collects the repeated --attach flag.
type attachments []string

func (l *attachments) String() string     { return strings.Join(*l, ",") }
func (l *attachments) Set(v string) error { *l = append(*l, v); return nil }

func (a *app) send(args []string) error {
	fs := a.flags("send")
	paneID, herdrSession := paneFlags(fs)
	noEnter := fs.Bool("no-enter", false, "type the text without pressing Enter")
	var attach attachments
	fs.Var(&attach, "attach", "a file from `motty-host upload` to paste before the text (repeatable)")
	if err := fs.Parse(args); err != nil {
		return err
	}
	for _, path := range attach {
		if !a.env.isUploadPath(path) {
			return fmt.Errorf("--attach takes files from motty-host upload, not %q", path)
		}
		if info, err := os.Stat(path); err != nil || !info.Mode().IsRegular() {
			return fmt.Errorf("attachment %s is gone from the host (uploads are kept for 7 days)", filepath.Base(path))
		}
	}
	target, err := a.paneInput(*paneID, *herdrSession)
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
	if strings.TrimSpace(text) == "" && len(attach) == 0 {
		return errors.New("nothing to send: the text comes on stdin")
	}
	if strings.ContainsAny(text, "\x00\x1b") {
		return errors.New("the text has control characters")
	}
	// An image becomes a chip by itself ("[Image #1] "); any other file stays a path in the prompt.
	for _, path := range attach {
		if imageExtensions[strings.ToLower(filepath.Ext(path))] {
			if err := target.pasteBracketed(path); err != nil {
				return err
			}
			time.Sleep(attachDelay)
			continue
		}
		if err := target.pasteBracketed(path + " "); err != nil {
			return err
		}
	}
	if strings.TrimSpace(text) != "" {
		if err := target.paste(text); err != nil {
			return err
		}
	}
	if *noEnter {
		return nil
	}
	time.Sleep(enterDelay)
	return target.keys("Enter")
}

// allowedKeys are the tmux key names `keys` sends: what Chat View's quick actions need.
var allowedKeys = map[string]bool{
	"Escape": true, "Enter": true, "Tab": true, "BTab": true, "Space": true, "BSpace": true,
	"Up": true, "Down": true, "Left": true, "Right": true, "C-c": true,
	"1": true, "2": true, "3": true, "4": true, "5": true, "6": true, "7": true, "8": true, "9": true,
}

func (a *app) keys(args []string) error {
	fs := a.flags("keys")
	paneID, herdrSession := paneFlags(fs)
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() == 0 {
		return errors.New("usage: motty-host keys --pane ID [--herdr SESSION] KEY...")
	}
	for _, key := range fs.Args() {
		if !allowedKeys[key] {
			return fmt.Errorf("key %q is not allowed", key)
		}
	}
	target, err := a.paneInput(*paneID, *herdrSession)
	if err != nil {
		return err
	}
	return target.keys(fs.Args()...)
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
	paneID, herdrSession := paneFlags(fs)
	if err := fs.Parse(args); err != nil {
		return err
	}
	answer := fs.Arg(0)
	if fs.NArg() != 1 || answer != "yes" && answer != "no" {
		return errors.New("usage: motty-host approve --pane ID [--herdr SESSION] (yes | no)")
	}
	target, err := a.paneInput(*paneID, *herdrSession)
	if err != nil {
		return err
	}
	// A PermissionRequest hook waiting for the phone takes the decision as from `answer`.
	var status *AgentStatus
	if *herdrSession != "" {
		status, _, err = a.findHerdrClaude(*herdrSession, *paneID)
	} else {
		status, _, err = a.findClaude(*paneID, "")
	}
	if err == nil && status != nil && status.Approval != nil && a.store().liveWaiter(status.Approval.ID) != nil {
		decision := decisionAllow
		if answer == "no" {
			decision = decisionDeny
		}
		return a.deliver(status.Approval.ID, decision)
	}
	screen, err := target.screen()
	if err != nil {
		return err
	}
	key := findApproval(screen)
	if key == "" {
		return errNoPrompt
	}
	if answer == "no" {
		// The prompt's own hint: Esc declines and lets the user tell Claude what to do instead.
		key = "Escape"
	}
	return target.keys(key)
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
