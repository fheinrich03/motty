package main

import (
	"bufio"
	"bytes"
	"encoding/json"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"
)

// Event categories. Only the notify categories are stored as events and wake the phone; the
// others just update the agent's status.
const (
	categoryApprovalRequired = "approval_required"
	categoryTaskComplete     = "task_complete"
	categoryInputRequired    = "input_required"
	categoryTaskStarted      = "task_started"
	categoryTest             = "test"
	// Claude Code's PermissionRequest: the dialog is up. Its Notification follows after a few
	// seconds and is what wakes the phone, so a prompt answered at the desk stays quiet.
	categoryApprovalPending = "approval_pending"
	// A new agent session that has not been given a task yet.
	categorySessionStart = "session_start"
)

// Agent status as shown by `motty-host sessions`.
const (
	statusWorking         = "working"
	statusWaitingApproval = "waiting_approval"
	statusWaitingInput    = "waiting_input"
	statusDone            = "done"
	statusIdle            = "idle"
)

const (
	maxMessageRunes = 200
	maxReplyRunes   = 4000
	maxDetailRunes  = 2000
	keepEvents      = 200
	dedupeWindow    = 3 * time.Second
	statusMaxAge    = 7 * 24 * time.Hour
)

// Tmux is where an agent runs in tmux; empty for an agent in herdr.
type Tmux struct {
	Session string `json:"session"`
	Window  string `json:"window"`
	Pane    string `json:"pane"`
}

// Event is one line of events.jsonl and one entry of `motty-host events --json`.
type Event struct {
	ID           string `json:"id"`
	Time         string `json:"time"`
	Agent        string `json:"agent"`
	Category     string `json:"category"`
	AgentSession string `json:"agent_session,omitempty"`
	Cwd          string `json:"cwd,omitempty"`
	Project      string `json:"project,omitempty"`
	Message      string `json:"message,omitempty"`
	Tmux         Tmux   `json:"tmux"`
	// Herdr is set instead of Tmux for an agent in a herdr pane.
	Herdr *Herdr `json:"herdr,omitempty"`
	// TranscriptPath only goes into the agent's status, for `motty-host chat`.
	TranscriptPath string `json:"-"`

	// Kept in the agent's status only, not in events.jsonl.
	Model     string    `json:"-"`
	Prompt    string    `json:"-"`
	LastReply string    `json:"-"`
	Approval  *Approval `json:"-"`
	// SessionEnd: the agent exited, forget it.
	End bool `json:"-"`
}

// Approval is a tool call waiting for the user's decision (Claude Code's PermissionRequest).
type Approval struct {
	ID     string `json:"id"`
	Tool   string `json:"tool"`
	Detail string `json:"detail,omitempty"`
}

// summary is the approval in one line, for notifications.
func (a *Approval) summary() string {
	if a.Detail == "" {
		return a.Tool
	}
	return a.Tool + ": " + a.Detail
}

// AgentStatus is the latest state of one agent session, kept in agents/<key>.json.
type AgentStatus struct {
	Agent        string `json:"agent"`
	AgentSession string `json:"agent_session,omitempty"`
	Status       string `json:"status"`
	Category     string `json:"category"`
	Cwd          string `json:"cwd,omitempty"`
	Message      string `json:"message,omitempty"`
	Updated      string `json:"updated"`
	Tmux         Tmux   `json:"tmux"`
	Herdr        *Herdr `json:"herdr,omitempty"`
	// TranscriptPath is the agent's session transcript (Claude Code only).
	TranscriptPath string `json:"transcript_path,omitempty"`
	Model          string `json:"model,omitempty"`
	// The user's last prompt, cut like a message.
	Prompt string `json:"prompt,omitempty"`
	// The agent's last answer, up to maxReplyRunes with line breaks kept.
	LastReply string    `json:"last_reply,omitempty"`
	Approval  *Approval `json:"approval,omitempty"`
}

func notifies(category string) bool {
	switch category {
	case categoryApprovalRequired, categoryTaskComplete, categoryInputRequired, categoryTest:
		return true
	}
	return false
}

func statusFor(category string) string {
	switch category {
	case categoryApprovalRequired, categoryApprovalPending:
		return statusWaitingApproval
	case categorySessionStart:
		return statusIdle
	case categoryInputRequired:
		return statusWaitingInput
	case categoryTaskStarted:
		return statusWorking
	}
	return statusDone
}

// truncate keeps the first maxMessageRunes runes of s with whitespace collapsed.
func truncate(s string) string {
	s = strings.Join(strings.Fields(s), " ")
	if utf8.RuneCountInString(s) <= maxMessageRunes {
		return s
	}
	runes := []rune(s)
	return string(runes[:maxMessageRunes-1]) + "…"
}

// truncateKeepLines cuts s to max runes but keeps its line breaks, for answers and commands.
func truncateKeepLines(s string, max int) string {
	s = strings.TrimSpace(s)
	if utf8.RuneCountInString(s) <= max {
		return s
	}
	runes := []rune(s)
	return string(runes[:max-1]) + "…"
}

type store struct {
	dir string
	now func() time.Time
}

func (s *store) eventsFile() string { return filepath.Join(s.dir, "events.jsonl") }

// record updates the agent's status and, for notify categories, appends an event. It reports
// whether a new event was stored (false for status-only categories and duplicates).
func (s *store) record(ev Event) (bool, error) {
	added := false
	err := withLock(s.dir, "lock", func() error {
		now := s.now()
		ev.Time = now.UTC().Format(time.RFC3339Nano)
		ev.Message = truncate(ev.Message)
		if ev.Project == "" && ev.Cwd != "" {
			ev.Project = filepath.Base(ev.Cwd)
		}
		previous, _ := s.readStatus(ev.Agent, ev.AgentSession)
		if ev.End {
			err := os.Remove(s.statusFile(ev.Agent, ev.AgentSession))
			if os.IsNotExist(err) {
				return nil
			}
			return err
		}
		status := mergeStatus(previous, ev)
		if ev.Category == categoryApprovalRequired && status.Approval != nil {
			// The Notification only says "Claude needs your permission"; the phone shows the command.
			ev.Message = truncate(status.Approval.summary())
			status.Message = ev.Message
		}
		if err := s.writeStatus(status); err != nil {
			return err
		}
		if !notifies(ev.Category) || isDuplicate(previous, ev, now) {
			return nil
		}
		events, err := s.readEvents()
		if err != nil {
			return err
		}
		ev.ID = nextID(events, now)
		events = append(events, ev)
		if len(events) > keepEvents {
			events = events[len(events)-keepEvents:]
		}
		added = true
		return s.writeEvents(events)
	})
	return added, err
}

// isDuplicate catches the same event reported twice in a row, e.g. OpenCode's session.idle and
// session.status for one turn.
func isDuplicate(previous *AgentStatus, ev Event, now time.Time) bool {
	if previous == nil || previous.Category != ev.Category || previous.Tmux.Pane != ev.Tmux.Pane {
		return false
	}
	updated, err := time.Parse(time.RFC3339Nano, previous.Updated)
	return err == nil && now.Sub(updated) < dedupeWindow
}

// nextID is the time in nanoseconds, kept above the last ID so IDs always increase.
func nextID(events []Event, now time.Time) string {
	id := now.UnixNano()
	if len(events) > 0 {
		if last, err := strconv.ParseInt(events[len(events)-1].ID, 10, 64); err == nil && last >= id {
			id = last + 1
		}
	}
	return strconv.FormatInt(id, 10)
}

func (s *store) readEvents() ([]Event, error) {
	data, err := readOptional(s.eventsFile())
	if err != nil {
		return nil, err
	}
	var events []Event
	scanner := bufio.NewScanner(bytes.NewReader(data))
	scanner.Buffer(make([]byte, 0, 64*1024), 1024*1024)
	for scanner.Scan() {
		var ev Event
		if json.Unmarshal(scanner.Bytes(), &ev) == nil && ev.ID != "" {
			events = append(events, ev)
		}
	}
	return events, scanner.Err()
}

func (s *store) writeEvents(events []Event) error {
	var buf bytes.Buffer
	for _, ev := range events {
		line, err := marshalCompact(ev)
		if err != nil {
			return err
		}
		buf.Write(line)
		buf.WriteByte('\n')
	}
	return writeFileAtomic(s.eventsFile(), buf.Bytes(), 0o600)
}

// eventsAfter returns stored events with an ID above after (all if after is empty), oldest first,
// at most limit of the newest.
func (s *store) eventsAfter(after string, limit int) ([]Event, error) {
	events, err := s.readEvents()
	if err != nil {
		return nil, err
	}
	var result []Event
	afterID, _ := strconv.ParseInt(after, 10, 64)
	for _, ev := range events {
		id, err := strconv.ParseInt(ev.ID, 10, 64)
		if err != nil || (after != "" && id <= afterID) {
			continue
		}
		result = append(result, ev)
	}
	if limit > 0 && len(result) > limit {
		result = result[len(result)-limit:]
	}
	if result == nil {
		result = []Event{}
	}
	return result, nil
}

var unsafeChars = regexp.MustCompile(`[^A-Za-z0-9._-]`)

func (s *store) statusFile(agent, session string) string {
	key := agent + "-" + orDefault(session, "default")
	return filepath.Join(s.dir, "agents", unsafeChars.ReplaceAllString(key, "_")+".json")
}

func (s *store) readStatus(agent, session string) (*AgentStatus, error) {
	data, err := readOptional(s.statusFile(agent, session))
	if err != nil || data == nil {
		return nil, err
	}
	var status AgentStatus
	if err := json.Unmarshal(data, &status); err != nil {
		return nil, err
	}
	return &status, nil
}

// mergeStatus is the agent's new status after ev. Model, prompt and last answer carry over from
// the previous status until an event brings new ones; a pending approval carries over only to the
// Notification that announces the same dialog.
func mergeStatus(previous *AgentStatus, ev Event) AgentStatus {
	status := AgentStatus{
		Agent:          ev.Agent,
		AgentSession:   ev.AgentSession,
		Status:         statusFor(ev.Category),
		Category:       ev.Category,
		Cwd:            ev.Cwd,
		Message:        ev.Message,
		Updated:        ev.Time,
		Tmux:           ev.Tmux,
		Herdr:          ev.Herdr,
		Model:          ev.Model,
		Prompt:         truncate(ev.Prompt),
		LastReply:      truncateKeepLines(ev.LastReply, maxReplyRunes),
		Approval:       ev.Approval,
		TranscriptPath: ev.TranscriptPath,
	}
	if previous == nil {
		return status
	}
	if status.Model == "" {
		status.Model = previous.Model
	}
	if status.Prompt == "" {
		status.Prompt = previous.Prompt
	}
	if status.LastReply == "" {
		status.LastReply = previous.LastReply
	}
	if status.Cwd == "" {
		status.Cwd = previous.Cwd
	}
	if status.TranscriptPath == "" {
		status.TranscriptPath = previous.TranscriptPath
	}
	if status.Approval == nil && ev.Category == categoryApprovalRequired && previous.Status == statusWaitingApproval {
		status.Approval = previous.Approval
	}
	return status
}

func (s *store) writeStatus(status AgentStatus) error {
	data, err := marshalCompact(status)
	if err != nil {
		return err
	}
	return writeFileAtomic(s.statusFile(status.Agent, status.AgentSession), data, 0o600)
}

// updateStatus changes an agent's stored status under the store lock; change returns false to
// leave it as it is. A missing status is not created.
func (s *store) updateStatus(agent, session string, change func(*AgentStatus) bool) error {
	return withLock(s.dir, "lock", func() error {
		status, err := s.readStatus(agent, session)
		if err != nil || status == nil {
			return err
		}
		if !change(status) {
			return nil
		}
		status.Updated = s.now().UTC().Format(time.RFC3339Nano)
		return s.writeStatus(*status)
	})
}

// statuses returns the latest status of every agent session, dropping week-old ones.
func (s *store) statuses() ([]AgentStatus, error) {
	dir := filepath.Join(s.dir, "agents")
	entries, err := os.ReadDir(dir)
	if os.IsNotExist(err) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	var result []AgentStatus
	for _, entry := range entries {
		if !strings.HasSuffix(entry.Name(), ".json") {
			continue
		}
		path := filepath.Join(dir, entry.Name())
		data, err := os.ReadFile(path)
		if err != nil {
			continue
		}
		var status AgentStatus
		if json.Unmarshal(data, &status) != nil {
			continue
		}
		if updated, err := time.Parse(time.RFC3339Nano, status.Updated); err == nil && s.now().Sub(updated) > statusMaxAge {
			os.Remove(path)
			continue
		}
		result = append(result, status)
	}
	return result, nil
}

// marshalCompact is json.Marshal without HTML escaping.
func marshalCompact(v any) ([]byte, error) {
	var buf bytes.Buffer
	enc := json.NewEncoder(&buf)
	enc.SetEscapeHTML(false)
	if err := enc.Encode(v); err != nil {
		return nil, err
	}
	return bytes.TrimRight(buf.Bytes(), "\n"), nil
}
