package main

import (
	"encoding/json"
	"strings"
	"testing"
)

const bin = "/home/me/.local/bin/motty-host"

func TestMergeClaudeSettingsIntoEmptyFile(t *testing.T) {
	out, err := mergeClaudeSettings(nil, bin)
	if err != nil {
		t.Fatal(err)
	}
	var settings struct {
		Hooks map[string][]hookGroup `json:"hooks"`
	}
	if err := json.Unmarshal(out, &settings); err != nil {
		t.Fatalf("invalid JSON: %v\n%s", err, out)
	}
	for _, event := range claudeEvents {
		groups := settings.Hooks[event]
		if len(groups) != 1 || len(groups[0].Hooks) != 1 {
			t.Fatalf("%s: want one group with one hook, got %+v", event, groups)
		}
		h := groups[0].Hooks[0]
		if h.Type != "command" || h.Command != bin+" hook claude" || h.Timeout != claudeTimeout(event) {
			t.Errorf("%s: unexpected hook %+v", event, h)
		}
		if groups[0].Matcher != nil {
			t.Errorf("%s: matcher set, want all notification types", event)
		}
	}
}

const userSettings = `{
  "model": "opus",
  "permissions": {"allow": ["Bash(ls:*)"], "deny": []},
  "hooks": {
    "Stop": [{"hooks": [{"type": "command", "command": "say done"}]}],
    "PreToolUse": [{"matcher": "Bash", "hooks": [{"type": "command", "command": "check <&> 1e3"}]}]
  },
  "cleanupPeriodDays": 99999999999999999999,
  "statusLine": {"type": "command", "command": "echo"}
}`

func TestMergeClaudeSettingsKeepsUserSettings(t *testing.T) {
	out, err := mergeClaudeSettings([]byte(userSettings), bin)
	if err != nil {
		t.Fatal(err)
	}
	text := string(out)
	// Key order, other hooks, odd numbers and HTML characters survive untouched.
	order := []string{`"model"`, `"permissions"`, `"hooks"`, `"cleanupPeriodDays"`, `"statusLine"`}
	last := -1
	for _, key := range order {
		i := strings.Index(text, key)
		if i <= last {
			t.Fatalf("key %s out of order:\n%s", key, text)
		}
		last = i
	}
	for _, want := range []string{`"say done"`, `"check <&> 1e3"`, `99999999999999999999`, `"matcher": "Bash"`} {
		if !strings.Contains(text, want) {
			t.Errorf("lost %s:\n%s", want, text)
		}
	}
	var settings struct {
		Hooks map[string][]hookGroup `json:"hooks"`
	}
	if err := json.Unmarshal(out, &settings); err != nil {
		t.Fatal(err)
	}
	stop := settings.Hooks["Stop"]
	if len(stop) != 2 || stop[0].Hooks[0].Command != "say done" || stop[1].Hooks[0].Command != bin+" hook claude" {
		t.Fatalf("Stop hooks: %+v", stop)
	}
	if !hasClaudeHooks(out) {
		t.Error("hasClaudeHooks = false after install")
	}
}

func TestMergeClaudeSettingsIsIdempotentAndReversible(t *testing.T) {
	once, err := mergeClaudeSettings([]byte(userSettings), bin)
	if err != nil {
		t.Fatal(err)
	}
	twice, err := mergeClaudeSettings(once, bin)
	if err != nil {
		t.Fatal(err)
	}
	if string(once) != string(twice) {
		t.Fatalf("second install changed the file:\n%s\n---\n%s", once, twice)
	}
	// A moved binary replaces the old entry instead of adding one.
	moved, err := mergeClaudeSettings(once, "/opt/motty host/motty-host")
	if err != nil {
		t.Fatal(err)
	}
	if strings.Count(string(moved), "hook claude") != len(claudeEvents) || !strings.Contains(string(moved), `'/opt/motty host/motty-host' hook claude`) {
		t.Fatalf("moved binary not replaced:\n%s", moved)
	}
	removed, err := mergeClaudeSettings(twice, "")
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(string(removed), "motty-host") {
		t.Fatalf("uninstall left motty-host entries:\n%s", removed)
	}
	if hasClaudeHooks(removed) {
		t.Error("hasClaudeHooks = true after uninstall")
	}
	for _, want := range []string{`"say done"`, `"PreToolUse"`} {
		if !strings.Contains(string(removed), want) {
			t.Errorf("uninstall removed %s", want)
		}
	}
	if strings.Contains(string(removed), `"Notification"`) || strings.Contains(string(removed), `"UserPromptSubmit"`) {
		t.Errorf("uninstall left empty events:\n%s", removed)
	}
}

func TestMergeClaudeSettingsUninstallOfOnlyOurHooksDropsHooksKey(t *testing.T) {
	installed, err := mergeClaudeSettings([]byte(`{"model": "opus"}`), bin)
	if err != nil {
		t.Fatal(err)
	}
	removed, err := mergeClaudeSettings(installed, "")
	if err != nil {
		t.Fatal(err)
	}
	if got := strings.TrimSpace(string(removed)); got != "{\n  \"model\": \"opus\"\n}" {
		t.Fatalf("got %s", got)
	}
}

func TestMergeClaudeSettingsRefusesBrokenFiles(t *testing.T) {
	for _, input := range []string{`{"hooks": `, `[1, 2]`, `{"hooks": []}`, `{"hooks": {"Stop": {}}}`, `{} {}`} {
		if _, err := mergeClaudeSettings([]byte(input), bin); err == nil {
			t.Errorf("%q: want error", input)
		}
	}
}

func TestShellQuote(t *testing.T) {
	cases := map[string]string{
		"/usr/local/bin/motty-host": "/usr/local/bin/motty-host",
		"/Users/a b/motty-host":     "'/Users/a b/motty-host'",
		"/tmp/it's":                 `'/tmp/it'\''s'`,
	}
	for in, want := range cases {
		if got := shellQuote(in); got != want {
			t.Errorf("shellQuote(%q) = %q, want %q", in, got, want)
		}
	}
}
