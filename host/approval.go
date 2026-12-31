package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"os/signal"
	"path/filepath"
	"regexp"
	"strings"
	"syscall"
	"time"
)

// How approvals from the phone reach Claude Code
//
// Claude Code runs the PermissionRequest hook when it shows its permission dialog, and keeps the
// dialog usable at the terminal while the hook runs (checked with Claude Code 2.1.352). The hook
// stores the request and then waits: for a decision that `motty-host answer` drops in the state
// dir, which it prints as the hook's allow or deny, or for the request to be settled without it
// (answered at the terminal, a newer event, the pane gone). A decision that arrives after the
// terminal answered is ignored by Claude Code, so the two never fight.
//
// Only "allow once" and "deny" are offered; "always allow" stays a terminal choice.

// approvalWait is how long a PermissionRequest hook waits for the phone. The hook's timeout in
// settings.json is a minute longer, so the hook ends on its own and Claude Code never kills it.
var approvalWait = time.Hour

const (
	approvalPoll = 250 * time.Millisecond
	// How often the waiting hook looks at its status and the pane.
	approvalCheckEvery = 6
	// How long `answer` waits for the hook to take a decision.
	answerTimeout = 5 * time.Second
)

const (
	decisionAllow = "allow"
	decisionDeny  = "deny"
)

// waiter is what a waiting hook leaves in approvals/<id>.json, so `answer` and `sessions` know
// it is there.
type waiter struct {
	Pid          int    `json:"pid"`
	Agent        string `json:"agent"`
	AgentSession string `json:"agent_session,omitempty"`
	Pane         string `json:"pane"`
}

func (s *store) approvalsDir() string { return filepath.Join(s.dir, "approvals") }

func (s *store) waiterFile(id string) string {
	return filepath.Join(s.approvalsDir(), unsafeChars.ReplaceAllString(id, "_")+".json")
}

func (s *store) decisionFile(id string) string {
	return filepath.Join(s.approvalsDir(), unsafeChars.ReplaceAllString(id, "_")+".decision")
}

// liveWaiter returns the hook waiting on request id, or nil if none is (any more).
func (s *store) liveWaiter(id string) *waiter {
	data, err := os.ReadFile(s.waiterFile(id))
	if err != nil {
		return nil
	}
	var w waiter
	if json.Unmarshal(data, &w) != nil || !processAlive(w.Pid) {
		return nil
	}
	return &w
}

// waiterDied tells a request whose hook was killed (Claude Code stops it on Esc) from one that
// never had a hook (older installs): only the first leaves its marker behind.
func (s *store) waiterDied(id string) bool {
	_, err := os.Stat(s.waiterFile(id))
	return err == nil && s.liveWaiter(id) == nil
}

func processAlive(pid int) bool {
	if pid <= 0 {
		return false
	}
	err := syscall.Kill(pid, 0)
	return err == nil || errors.Is(err, syscall.EPERM)
}

var (
	dialogYes = regexp.MustCompile(`(?m)^[\s│|]*(?:❯|›|>)?\s*1\.\s+Yes\b`)
	dialogNo  = regexp.MustCompile(`(?m)^[\s│|]*(?:❯|›|>)?\s*\d\.\s+No\b`)
)

// dialogVisible tells whether a pane shows Claude Code's permission dialog ("1. Yes" … "N. No").
// It only decides when a waiting hook gives up, after it saw the dialog once, so a changed dialog
// makes the hook wait for its timeout instead of answering anything.
func dialogVisible(screen string) bool {
	return dialogYes.MatchString(screen) && dialogNo.MatchString(screen)
}

// awaitDecision runs in Claude Code's PermissionRequest hook after the request was stored. It
// prints the hook's decision if the phone answers, and nothing if the request is settled
// elsewhere or the wait times out (Claude Code then keeps its dialog).
// readScreen reads the agent's pane: tmux's capture or herdr's pane read.
func (a *app) awaitDecision(ev Event, readScreen func() (string, error)) {
	s := a.store()
	id := ev.Approval.ID
	pane := ev.Tmux.Pane
	if ev.Herdr != nil {
		pane = ev.Herdr.Pane
	}
	marker, err := marshalCompact(waiter{Pid: os.Getpid(), Agent: ev.Agent, AgentSession: ev.AgentSession, Pane: pane})
	if err != nil {
		return
	}
	if err := writeFileAtomic(s.waiterFile(id), marker, 0o600); err != nil {
		a.log("approval %s: %v", id, err)
		return
	}
	defer os.Remove(s.waiterFile(id))
	defer os.Remove(s.decisionFile(id))
	// Esc at the terminal makes Claude Code stop the hook: the turn was interrupted.
	stopped := make(chan os.Signal, 1)
	signal.Notify(stopped, syscall.SIGTERM, syscall.SIGINT, syscall.SIGHUP)
	defer signal.Stop(stopped)

	deadline := a.now().Add(approvalWait)
	seenDialog, misses, captureFailures := false, 0, 0
	for tick := 0; a.now().Before(deadline); tick++ {
		select {
		case <-stopped:
			a.clearApproval(ev, statusWaitingInput, categoryInputRequired, interruptedMessage)
			a.log("approval %s: stopped by the agent", id)
			return
		default:
		}
		if data, err := os.ReadFile(s.decisionFile(id)); err == nil {
			a.decide(ev, strings.TrimSpace(string(data)))
			return
		}
		if tick%approvalCheckEvery == 0 {
			if !a.stillPending(ev) {
				return
			}
			screen, err := readScreen()
			if err != nil {
				// The signal that stops this hook also stops its tmux call; look again next round.
				if captureFailures++; captureFailures >= 2 {
					a.log("approval %s: pane %s gone", id, pane)
					return
				}
				time.Sleep(approvalPoll)
				continue
			}
			captureFailures = 0
			if dialogVisible(screen) {
				seenDialog, misses = true, 0
			} else if seenDialog {
				if misses++; misses >= 2 {
					a.settledInTerminal(ev, screen)
					return
				}
			}
		}
		time.Sleep(approvalPoll)
	}
	a.log("approval %s: no answer from the phone in %s", id, approvalWait)
}

// stillPending tells whether the agent's status still points at this request; any newer hook
// (a new request, a prompt, Stop, SessionEnd) replaced it.
func (a *app) stillPending(ev Event) bool {
	status, err := a.store().readStatus(ev.Agent, ev.AgentSession)
	return err == nil && status != nil && status.Approval != nil && status.Approval.ID == ev.Approval.ID
}

const interruptedMessage = "Interrupted in the terminal"

// hookDecision is Claude Code's PermissionRequest hook output.
type hookDecision struct {
	HookSpecificOutput struct {
		HookEventName string `json:"hookEventName"`
		Decision      struct {
			Behavior string `json:"behavior"`
			Message  string `json:"message,omitempty"`
		} `json:"decision"`
	} `json:"hookSpecificOutput"`
}

func (a *app) decide(ev Event, decision string) {
	var out hookDecision
	out.HookSpecificOutput.HookEventName = "PermissionRequest"
	message := "Allowed from motty"
	if decision == decisionAllow {
		out.HookSpecificOutput.Decision.Behavior = "allow"
	} else {
		out.HookSpecificOutput.Decision.Behavior = "deny"
		out.HookSpecificOutput.Decision.Message = "The user denied this from the motty app."
		message = "Denied from motty"
	}
	data, err := marshalCompact(out)
	if err != nil {
		return
	}
	a.stdout.Write(append(data, '\n'))
	a.clearApproval(ev, statusWorking, categoryTaskStarted, message)
	a.log("approval %s: %s from the phone", ev.Approval.ID, decision)
}

// settledInTerminal: the dialog went away without the phone. Claude Code works on after "Yes";
// after Esc ("No") it shows "Interrupted" and waits for the user.
func (a *app) settledInTerminal(ev Event, screen string) {
	if strings.Contains(screen, "Interrupted") {
		a.clearApproval(ev, statusWaitingInput, categoryInputRequired, interruptedMessage)
	} else {
		a.clearApproval(ev, statusWorking, categoryTaskStarted, "Answered in the terminal")
	}
	a.log("approval %s: answered in the terminal", ev.Approval.ID)
}

func (a *app) clearApproval(ev Event, status, category, message string) {
	err := a.store().updateStatus(ev.Agent, ev.AgentSession, func(st *AgentStatus) bool {
		if st.Approval == nil || st.Approval.ID != ev.Approval.ID {
			return false
		}
		st.Approval, st.Status, st.Category, st.Message = nil, status, category, message
		return true
	})
	if err != nil {
		a.log("approval %s: %v", ev.Approval.ID, err)
	}
}

// actionReport is what `answer` and `focus` print with --json. A refusal is ok=false with
// exit 0, so the app can show the reason; only broken calls exit non-zero.
type actionReport struct {
	Version int    `json:"version"`
	OK      bool   `json:"ok"`
	Error   string `json:"error,omitempty"`
}

func (a *app) report(asJSON bool, refusal error) error {
	if asJSON {
		report := actionReport{Version: jsonVersion, OK: refusal == nil}
		if refusal != nil {
			report.Error = refusal.Error()
		}
		return a.printJSON(report)
	}
	if refusal != nil {
		return refusal
	}
	fmt.Fprintln(a.stdout, "ok")
	return nil
}

// --- answer ---

func (a *app) answer(args []string) error {
	fs := a.flags("answer")
	asJSON := fs.Bool("json", false, "print JSON")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() != 2 || (fs.Arg(1) != decisionAllow && fs.Arg(1) != decisionDeny) {
		return errors.New("usage: motty-host answer [--json] REQUEST_ID (allow | deny)")
	}
	return a.report(*asJSON, a.deliver(fs.Arg(0), fs.Arg(1)))
}

// deliver hands a decision to the hook waiting on request id and waits until it took it.
func (a *app) deliver(id, decision string) error {
	s := a.store()
	if s.liveWaiter(id) == nil {
		return errors.New("this request is no longer waiting: it was answered or it timed out; open the terminal")
	}
	if err := writeFileAtomic(s.decisionFile(id), []byte(decision), 0o600); err != nil {
		return err
	}
	deadline := time.Now().Add(answerTimeout)
	for time.Now().Before(deadline) {
		if _, err := os.Stat(s.waiterFile(id)); os.IsNotExist(err) {
			return nil
		}
		time.Sleep(50 * time.Millisecond)
	}
	os.Remove(s.decisionFile(id))
	return errors.New("the agent did not take the answer; open the terminal")
}

// --- focus ---

const focusUsage = "usage: motty-host focus --pane PANE [--json]\n       motty-host focus --herdr SESSION (--workspace ID | --tab ID | --pane ID) [--json]"

// focus selects what attaching shows: a tmux pane (and its window), or a herdr workspace, tab or
// pane. herdr moves every client attached to the session at once.
func (a *app) focus(args []string) error {
	fs := a.flags("focus")
	asJSON := fs.Bool("json", false, "print JSON")
	paneID := fs.String("pane", "", "tmux pane id, like %3, or with --herdr a herdr pane id, like w1:p3")
	session := fs.String("herdr", "", "herdr session name")
	workspace := fs.String("workspace", "", "herdr workspace id, like w1")
	tab := fs.String("tab", "", "herdr tab id, like w1:t2")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if *session != "" {
		return a.report(*asJSON, a.focusHerdr(*session, *workspace, *tab, *paneID))
	}
	if *paneID == "" || *workspace != "" || *tab != "" {
		return errors.New(focusUsage)
	}
	t, refusal := a.paneTmux(*paneID)
	if refusal == nil {
		refusal = t.focus(*paneID)
	}
	return a.report(*asJSON, refusal)
}

func (a *app) focusHerdr(session, workspace, tab, pane string) error {
	targets := 0
	for _, id := range []string{workspace, tab, pane} {
		if id == "" {
			continue
		}
		targets++
		if !validHerdrID(id) {
			return fmt.Errorf("invalid herdr id %q", id)
		}
	}
	if targets != 1 {
		return errors.New(focusUsage)
	}
	if !validHerdrSession(session) {
		return fmt.Errorf("invalid herdr session %q", session)
	}
	h := findHerdr(a.env)
	if h == nil {
		return errors.New("herdr not found")
	}
	switch {
	case workspace != "":
		return h.focusWorkspace(session, workspace)
	case tab != "":
		return h.focusTab(session, tab)
	default:
		return h.focusPane(session, pane)
	}
}
