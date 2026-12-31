package main

import (
	"encoding/json"
	"fmt"
	"strconv"
	"strings"
	"time"
)

// claudeInput holds the fields motty-host reads from a Claude Code hook's stdin. All are optional:
// unknown events and missing fields must never make a hook fail.
type claudeInput struct {
	SessionID            string          `json:"session_id"`
	TranscriptPath       string          `json:"transcript_path"`
	Cwd                  string          `json:"cwd"`
	HookEventName        string          `json:"hook_event_name"`
	Message              string          `json:"message"`
	Title                string          `json:"title"`
	NotificationType     string          `json:"notification_type"`
	LastAssistantMessage string          `json:"last_assistant_message"`
	Prompt               string          `json:"prompt"`
	Model                string          `json:"model"`
	Source               string          `json:"source"`
	ToolName             string          `json:"tool_name"`
	ToolInput            json.RawMessage `json:"tool_input"`
}

// parseClaude maps a Claude Code hook (Stop, Notification, UserPromptSubmit, PermissionRequest,
// SessionStart, SessionEnd) to an event; ok is false for anything motty does not report.
func parseClaude(stdin []byte) (Event, bool) {
	var in claudeInput
	if json.Unmarshal(stdin, &in) != nil {
		return Event{}, false
	}
	ev := Event{Agent: "claude", AgentSession: in.SessionID, Cwd: in.Cwd, Model: in.Model, TranscriptPath: in.TranscriptPath}
	switch in.HookEventName {
	case "Stop":
		ev.Category = categoryTaskComplete
		ev.Message = in.LastAssistantMessage
		ev.LastReply = in.LastAssistantMessage
	case "UserPromptSubmit":
		ev.Category = categoryTaskStarted
		ev.Message = in.Prompt
		ev.Prompt = in.Prompt
	case "PermissionRequest":
		ev.Category = categoryApprovalPending
		ev.Approval = &Approval{ID: newRequestID(), Tool: in.ToolName, Detail: toolDetail(in.ToolName, in.ToolInput)}
		ev.Message = ev.Approval.summary()
	case "SessionStart":
		// A compaction happens mid-task and changes nothing the phone shows.
		if in.Source == "compact" {
			return Event{}, false
		}
		ev.Category = categorySessionStart
	case "SessionEnd":
		ev.Category = categorySessionStart
		ev.End = true
	case "Notification":
		ev.Message = in.Message
		switch in.NotificationType {
		case "permission_prompt":
			ev.Category = categoryApprovalRequired
		case "elicitation_dialog", "elicitation_url_dialog", "agent_needs_input":
			ev.Category = categoryInputRequired
		case "":
			// Older Claude Code versions sent no type; only the permission message matters there,
			// the other one is the idle reminder.
			if !strings.Contains(strings.ToLower(in.Message), "permission") {
				return Event{}, false
			}
			ev.Category = categoryApprovalRequired
		default:
			// idle_prompt comes a minute after Stop and only repeats it; auth and other notices
			// need no phone.
			return Event{}, false
		}
	default:
		return Event{}, false
	}
	return ev, true
}

// newRequestID names one approval request; the waiting hook and `motty-host answer` meet on it.
func newRequestID() string { return strconv.FormatInt(time.Now().UnixNano(), 36) }

// toolDetail is what a tool call does, in the words the permission dialog shows: the command,
// the file, the URL; for other tools their input as compact JSON.
func toolDetail(tool string, input json.RawMessage) string {
	var fields map[string]any
	if json.Unmarshal(input, &fields) != nil {
		return ""
	}
	for _, key := range []string{"command", "file_path", "notebook_path", "url", "query", "pattern", "path"} {
		if value, ok := fields[key].(string); ok && value != "" {
			return truncateKeepLines(value, maxDetailRunes)
		}
	}
	compact, err := marshalCompact(fields)
	if err != nil || string(compact) == "{}" || string(compact) == "null" {
		return ""
	}
	return truncateKeepLines(string(compact), maxDetailRunes)
}

// codexNotification is the JSON Codex appends as the last argument of its notify program.
type codexNotification struct {
	Type                 string `json:"type"`
	ThreadID             string `json:"thread-id"`
	TurnID               string `json:"turn-id"`
	Cwd                  string `json:"cwd"`
	LastAssistantMessage string `json:"last-assistant-message"`
}

func parseCodex(args []string) (Event, bool) {
	if len(args) == 0 {
		return Event{}, false
	}
	var in codexNotification
	if json.Unmarshal([]byte(args[len(args)-1]), &in) != nil || in.Type != "agent-turn-complete" {
		return Event{}, false
	}
	return Event{
		Agent:        "codex",
		Category:     categoryTaskComplete,
		AgentSession: in.ThreadID,
		Cwd:          in.Cwd,
		Message:      in.LastAssistantMessage,
		LastReply:    in.LastAssistantMessage,
	}, true
}

// opencodeData is what the motty-host OpenCode plugin passes: the event's data plus the directory.
type opencodeData struct {
	SessionID string   `json:"sessionID"`
	Directory string   `json:"directory"`
	Action    string   `json:"action"`
	Resources []string `json:"resources"`
	Message   string   `json:"message"`
}

// parseOpencode handles `motty-host hook opencode idle|permission <json>`.
func parseOpencode(args []string) (Event, bool) {
	if len(args) < 2 {
		return Event{}, false
	}
	var in opencodeData
	if json.Unmarshal([]byte(args[1]), &in) != nil {
		return Event{}, false
	}
	ev := Event{Agent: "opencode", AgentSession: in.SessionID, Cwd: in.Directory}
	switch args[0] {
	case "idle":
		ev.Category = categoryTaskComplete
	case "permission":
		ev.Category = categoryApprovalRequired
		ev.Message = in.Message
		if ev.Message == "" && in.Action != "" {
			ev.Message = strings.TrimSpace(fmt.Sprintf("%s %s", in.Action, strings.Join(in.Resources, " ")))
		}
	default:
		return Event{}, false
	}
	return ev, true
}
