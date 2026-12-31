package main

import "testing"

func TestParseClaude(t *testing.T) {
	cases := []struct {
		name     string
		stdin    string
		category string
		message  string
		ok       bool
	}{
		{"stop", `{"session_id":"s1","cwd":"/p","hook_event_name":"Stop","stop_hook_active":false,"last_assistant_message":"All tests pass."}`, categoryTaskComplete, "All tests pass.", true},
		{"permission", `{"session_id":"s1","hook_event_name":"Notification","message":"Claude needs your permission to use Bash","notification_type":"permission_prompt"}`, categoryApprovalRequired, "Claude needs your permission to use Bash", true},
		{"elicitation", `{"hook_event_name":"Notification","message":"Pick one","notification_type":"elicitation_dialog"}`, categoryInputRequired, "Pick one", true},
		{"idle reminder", `{"hook_event_name":"Notification","message":"Claude is waiting for your input","notification_type":"idle_prompt"}`, "", "", false},
		{"auth", `{"hook_event_name":"Notification","notification_type":"auth_success"}`, "", "", false},
		{"untyped permission", `{"hook_event_name":"Notification","message":"Claude needs your permission to use Edit"}`, categoryApprovalRequired, "Claude needs your permission to use Edit", true},
		{"untyped idle", `{"hook_event_name":"Notification","message":"Claude is waiting for your input"}`, "", "", false},
		{"prompt", `{"hook_event_name":"UserPromptSubmit","prompt":"fix it"}`, categoryTaskStarted, "fix it", true},
		{"other event", `{"hook_event_name":"PreToolUse"}`, "", "", false},
		{"garbage", `not json`, "", "", false},
	}
	for _, c := range cases {
		ev, ok := parseClaude([]byte(c.stdin))
		if ok != c.ok || ev.Category != c.category || ev.Message != c.message {
			t.Errorf("%s: got %+v %v", c.name, ev, ok)
		}
		if ok && ev.Agent != "claude" {
			t.Errorf("%s: agent %q", c.name, ev.Agent)
		}
	}
	ev, ok := parseClaude([]byte(`{"session_id":"s1","hook_event_name":"PermissionRequest","model":"claude-opus-5-5","tool_name":"Bash","tool_input":{"command":"make build","description":"Build"}}`))
	if !ok || ev.Category != categoryApprovalPending || ev.Approval == nil || ev.Approval.Tool != "Bash" || ev.Approval.Detail != "make build" || ev.Approval.ID == "" || ev.Model != "claude-opus-5-5" {
		t.Errorf("permission request: %+v %+v %v", ev, ev.Approval, ok)
	}
	ev, _ = parseClaude([]byte(`{"hook_event_name":"PermissionRequest","tool_name":"mcp__db__query","tool_input":{"sql":"select 1"}}`))
	if ev.Approval == nil || ev.Approval.Detail != `{"sql":"select 1"}` {
		t.Errorf("other tool detail: %+v", ev.Approval)
	}
	ev, ok = parseClaude([]byte(`{"session_id":"s1","hook_event_name":"SessionStart","source":"startup","model":"claude-haiku-5-5"}`))
	if !ok || ev.Category != categorySessionStart || ev.End || ev.Model != "claude-haiku-5-5" {
		t.Errorf("session start: %+v %v", ev, ok)
	}
	if _, ok := parseClaude([]byte(`{"hook_event_name":"SessionStart","source":"compact"}`)); ok {
		t.Error("compaction reported")
	}
	if ev, ok := parseClaude([]byte(`{"session_id":"s1","hook_event_name":"SessionEnd","reason":"prompt_input_exit"}`)); !ok || !ev.End {
		t.Errorf("session end: %+v %v", ev, ok)
	}
	ev, _ = parseClaude([]byte(`{"hook_event_name":"Stop","last_assistant_message":"Line one.\n\nLine two."}`))
	if ev.LastReply != "Line one.\n\nLine two." {
		t.Errorf("last reply: %q", ev.LastReply)
	}
	ev, _ = parseClaude([]byte(`{"session_id":"abc","cwd":"/src/motty","hook_event_name":"Stop"}`))
	if ev.AgentSession != "abc" || ev.Cwd != "/src/motty" {
		t.Errorf("session fields: %+v", ev)
	}
}

func TestParseCodex(t *testing.T) {
	payload := `{"type":"agent-turn-complete","thread-id":"t1","turn-id":"u1","cwd":"/src/app","input-messages":["fix"],"last-assistant-message":"Done."}`
	ev, ok := parseCodex([]string{"--unrelated", payload})
	if !ok || ev.Agent != "codex" || ev.Category != categoryTaskComplete || ev.AgentSession != "t1" || ev.Cwd != "/src/app" || ev.Message != "Done." {
		t.Fatalf("got %+v %v", ev, ok)
	}
	if _, ok := parseCodex([]string{`{"type":"something-else"}`}); ok {
		t.Error("unknown type accepted")
	}
	if _, ok := parseCodex(nil); ok {
		t.Error("no argument accepted")
	}
}

func TestParseOpencode(t *testing.T) {
	ev, ok := parseOpencode([]string{"idle", `{"sessionID":"ses_1","directory":"/src/web"}`})
	if !ok || ev.Category != categoryTaskComplete || ev.AgentSession != "ses_1" || ev.Cwd != "/src/web" {
		t.Fatalf("idle: %+v %v", ev, ok)
	}
	ev, ok = parseOpencode([]string{"permission", `{"sessionID":"ses_1","action":"bash","resources":["rm -rf build"],"directory":"/src/web"}`})
	if !ok || ev.Category != categoryApprovalRequired || ev.Message != "bash rm -rf build" {
		t.Fatalf("permission: %+v %v", ev, ok)
	}
	ev, _ = parseOpencode([]string{"permission", `{"sessionID":"ses_1","action":"bash","message":"Run the build?"}`})
	if ev.Message != "Run the build?" {
		t.Fatalf("permission message: %+v", ev)
	}
	if _, ok := parseOpencode([]string{"other", `{}`}); ok {
		t.Error("unknown kind accepted")
	}
}
