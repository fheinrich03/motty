package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"strings"
)

// Claude Code events motty-host hooks into. UserPromptSubmit only marks the agent as working,
// SessionStart and SessionEnd add and drop it, PermissionRequest holds the approval for the phone.
var claudeEvents = []string{"Stop", "Notification", "UserPromptSubmit", "PermissionRequest", "SessionStart", "SessionEnd"}

// claudeTimeout is the hook timeout per event, in seconds. The PermissionRequest hook waits for
// the phone (approvalWait) and ends a minute before Claude Code would stop it.
func claudeTimeout(event string) int {
	if event == "PermissionRequest" {
		return int(approvalWait.Seconds()) + 60
	}
	return 10
}

// member is one key of a JSON object; objects are kept as ordered members so a rewrite of
// settings.json keeps the user's key order and formatting choices of values.
type member struct {
	key   string
	value json.RawMessage
}

func parseObject(data []byte) ([]member, error) {
	dec := json.NewDecoder(bytes.NewReader(data))
	dec.UseNumber()
	tok, err := dec.Token()
	if err != nil {
		return nil, err
	}
	if delim, ok := tok.(json.Delim); !ok || delim != '{' {
		return nil, errors.New("not a JSON object")
	}
	var members []member
	for dec.More() {
		tok, err := dec.Token()
		if err != nil {
			return nil, err
		}
		key, ok := tok.(string)
		if !ok {
			return nil, errors.New("object key is not a string")
		}
		var value json.RawMessage
		if err := dec.Decode(&value); err != nil {
			return nil, err
		}
		members = append(members, member{key, value})
	}
	if _, err := dec.Token(); err != nil {
		return nil, err
	}
	if _, err := dec.Token(); err == nil {
		return nil, errors.New("trailing data after JSON object")
	}
	return members, nil
}

func marshalObject(members []member) ([]byte, error) {
	var buf bytes.Buffer
	buf.WriteByte('{')
	for i, m := range members {
		if i > 0 {
			buf.WriteByte(',')
		}
		key, err := marshalCompact(m.key)
		if err != nil {
			return nil, err
		}
		buf.Write(key)
		buf.WriteByte(':')
		buf.Write(m.value)
	}
	buf.WriteByte('}')
	return buf.Bytes(), nil
}

func getMember(members []member, key string) (json.RawMessage, bool) {
	for _, m := range members {
		if m.key == key {
			return m.value, true
		}
	}
	return nil, false
}

// setMember replaces key's value, appends it if missing, or removes it if value is nil.
func setMember(members []member, key string, value json.RawMessage) []member {
	for i, m := range members {
		if m.key == key {
			if value == nil {
				return append(members[:i:i], members[i+1:]...)
			}
			members[i].value = value
			return members
		}
	}
	if value == nil {
		return members
	}
	return append(members, member{key, value})
}

// hookGroup is a matcher group in a Claude Code hooks array.
type hookGroup struct {
	Matcher *string       `json:"matcher,omitempty"`
	Hooks   []hookHandler `json:"hooks"`
}

type hookHandler struct {
	Type    string `json:"type"`
	Command string `json:"command"`
	Timeout int    `json:"timeout,omitempty"`
}

func claudeCommand(bin string) string { return shellQuote(bin) + " hook claude" }

// isMottyGroup tells a group motty-host wrote: every handler runs `motty-host ... hook claude`.
func isMottyGroup(raw json.RawMessage) bool {
	var group hookGroup
	if json.Unmarshal(raw, &group) != nil || len(group.Hooks) == 0 {
		return false
	}
	for _, h := range group.Hooks {
		if !strings.Contains(h.Command, "motty-host") || !strings.HasSuffix(h.Command, " hook claude") {
			return false
		}
	}
	return true
}

// mergeClaudeSettings returns settings.json content with motty-host's hook groups added (install)
// or removed (bin == ""). Other keys, events and hooks stay as they are.
func mergeClaudeSettings(data []byte, bin string) ([]byte, error) {
	var settings []member
	if len(bytes.TrimSpace(data)) > 0 {
		var err error
		if settings, err = parseObject(data); err != nil {
			return nil, fmt.Errorf("settings.json is not valid JSON, not touching it: %w", err)
		}
	}
	var hooks []member
	if raw, ok := getMember(settings, "hooks"); ok && string(raw) != "null" {
		var err error
		if hooks, err = parseObject(raw); err != nil {
			return nil, fmt.Errorf("settings.json \"hooks\" is not an object, not touching it: %w", err)
		}
	}
	for _, event := range claudeEvents {
		var groups []json.RawMessage
		if raw, ok := getMember(hooks, event); ok && string(raw) != "null" {
			if err := json.Unmarshal(raw, &groups); err != nil {
				return nil, fmt.Errorf("settings.json hooks.%s is not an array, not touching it: %w", event, err)
			}
		}
		kept := groups[:0:0]
		for _, g := range groups {
			if !isMottyGroup(g) {
				kept = append(kept, g)
			}
		}
		if bin != "" {
			ours, err := marshalCompact(hookGroup{Hooks: []hookHandler{{Type: "command", Command: claudeCommand(bin), Timeout: claudeTimeout(event)}}})
			if err != nil {
				return nil, err
			}
			kept = append(kept, ours)
		}
		if len(kept) == 0 {
			hooks = setMember(hooks, event, nil)
			continue
		}
		value, err := marshalArray(kept)
		if err != nil {
			return nil, err
		}
		hooks = setMember(hooks, event, value)
	}
	if len(hooks) == 0 {
		settings = setMember(settings, "hooks", nil)
	} else {
		value, err := marshalObject(hooks)
		if err != nil {
			return nil, err
		}
		settings = setMember(settings, "hooks", value)
	}
	compact, err := marshalObject(settings)
	if err != nil {
		return nil, err
	}
	var out bytes.Buffer
	if err := json.Indent(&out, compact, "", "  "); err != nil {
		return nil, err
	}
	out.WriteByte('\n')
	return out.Bytes(), nil
}

func marshalArray(items []json.RawMessage) (json.RawMessage, error) {
	var buf bytes.Buffer
	buf.WriteByte('[')
	for i, item := range items {
		if i > 0 {
			buf.WriteByte(',')
		}
		buf.Write(item)
	}
	buf.WriteByte(']')
	return buf.Bytes(), nil
}

// hasClaudeHooks tells whether settings.json has motty-host's Stop hook.
func hasClaudeHooks(data []byte) bool {
	settings, err := parseObject(data)
	if err != nil {
		return false
	}
	raw, ok := getMember(settings, "hooks")
	if !ok {
		return false
	}
	hooks, err := parseObject(raw)
	if err != nil {
		return false
	}
	raw, ok = getMember(hooks, "Stop")
	if !ok {
		return false
	}
	var groups []json.RawMessage
	if json.Unmarshal(raw, &groups) != nil {
		return false
	}
	for _, g := range groups {
		if isMottyGroup(g) {
			return true
		}
	}
	return false
}

// shellQuote quotes s for sh unless it only has safe characters.
func shellQuote(s string) string {
	safe := s != ""
	for _, r := range s {
		if !(r >= 'a' && r <= 'z' || r >= 'A' && r <= 'Z' || r >= '0' && r <= '9' || strings.ContainsRune("/._-+:@%", r)) {
			safe = false
			break
		}
	}
	if safe {
		return s
	}
	return "'" + strings.ReplaceAll(s, "'", `'\''`) + "'"
}
