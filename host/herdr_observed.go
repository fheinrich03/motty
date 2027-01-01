package main

import (
	"os"
	"path/filepath"
	"sort"
	"strings"
	"time"
)

// A Claude Code that runs in a herdr pane without motty-host's hooks (it started before they were
// installed, or they never fired) leaves no status file. herdr still knows it: its own Claude Code
// integration reports the session id on the pane. withObservedClaude turns those panes into
// statuses, so `sessions` lists them and `chat --herdr` reads their transcript like any other.

// herdrClaudeSession is the Claude Code session id herdr reports for a pane, and the transcript
// path when herdr reported the session file instead of an id.
func herdrClaudeSession(pane herdrPaneInfo) (id, path string) {
	if pane.AgentSession == nil {
		return "", ""
	}
	// The session's own agent counts: the pane's agent comes from herdr's process detection and
	// is missing where herdr has not (or cannot) see the process, e.g. a session reported by hand.
	agent := firstNonEmpty(pane.AgentSession.Agent, pane.Agent)
	value := pane.AgentSession.Value
	if value == "" || agent != "claude" || (pane.Agent != "" && pane.Agent != "claude") {
		return "", ""
	}
	if pane.AgentSession.Kind == "path" {
		return strings.TrimSuffix(filepath.Base(value), ".jsonl"), value
	}
	return value, ""
}

// herdrObservedStatus maps herdr's agent_status to a motty status and category. herdr cannot tell
// an approval from a question ("blocked"), the screen decides when the app answers.
func herdrObservedStatus(herdrStatus string) (status, category string) {
	switch herdrStatus {
	case "working":
		return statusWorking, categoryTaskStarted
	case "blocked":
		return statusWaitingInput, categoryInputRequired
	case "done":
		return statusDone, categoryTaskComplete
	}
	return statusIdle, categorySessionStart
}

// withObservedClaude returns statuses plus one for each pane of session where herdr sees Claude
// Code with a session whose transcript exists, and no hook status says so already. Updated is the
// transcript's last change. The result is sorted newest first, like the statuses it extends.
func (a *app) withObservedClaude(session string, panes []herdrPaneInfo, statuses []AgentStatus) []AgentStatus {
	hooked := map[string]bool{}
	for _, st := range statuses {
		if st.Agent == "claude" && st.Herdr != nil && st.Herdr.Session == session {
			hooked[st.Herdr.Pane] = true
		}
	}
	extended := statuses
	for _, pane := range panes {
		id, path := herdrClaudeSession(pane)
		if id == "" || hooked[pane.PaneID] || !validHerdrID(pane.PaneID) {
			continue
		}
		status, category := herdrObservedStatus(pane.AgentStatus)
		observed := AgentStatus{
			Agent: "claude", AgentSession: id, Status: status, Category: category, Cwd: pane.Cwd,
			Herdr:          &Herdr{Session: session, Workspace: pane.WorkspaceID, Tab: pane.TabID, Pane: pane.PaneID},
			TranscriptPath: path,
		}
		transcript := a.transcriptPath(&observed)
		if transcript == "" {
			continue
		}
		observed.TranscriptPath = transcript
		if info, err := os.Stat(transcript); err == nil {
			observed.Updated = info.ModTime().UTC().Format(time.RFC3339)
		}
		extended = append(extended[:len(extended):len(extended)], observed)
	}
	if len(extended) != len(statuses) {
		sort.Slice(extended, func(i, j int) bool { return extended[i].Updated > extended[j].Updated })
	}
	return extended
}
