package main

import (
	"encoding/json"
	"fmt"
	"strings"
)

// claudeInput holds the fields motty-host reads from a Claude Code hook's stdin. All are optional:
// unknown events and missing fields must never make a hook fail.
type claudeInput struct {
	SessionID            string `json:"session_id"`
	TranscriptPath       string `json:"transcript_path"`
	Cwd                  string `json:"cwd"`
	HookEventName        string `json:"hook_event_name"`
	Message              string `json:"message"`
	Title                string `json:"title"`
	NotificationType     string `json:"notification_type"`
	LastAssistantMessage string `json:"last_assistant_message"`
	Prompt               string `json:"prompt"`
}

// parseClaude maps a Claude Code hook (Stop, Notification, UserPromptSubmit) to an event; ok is
// false for anything motty does not report.
func parseClaude(stdin []byte) (Event, bool) {
	var in claudeInput
	if json.Unmarshal(stdin, &in) != nil {
		return Event{}, false
	}
	ev := Event{Agent: "claude", AgentSession: in.SessionID, Cwd: in.Cwd, TranscriptPath: in.TranscriptPath}
	switch in.HookEventName {
	case "Stop":
		ev.Category = categoryTaskComplete
		ev.Message = in.LastAssistantMessage
	case "UserPromptSubmit":
		ev.Category = categoryTaskStarted
		ev.Message = in.Prompt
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
