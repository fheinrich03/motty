package main

import (
	"errors"
	"fmt"
	"strings"
)

const codexMarker = "# motty-host: notify Codex turn ends to motty (motty-host uninstall removes this)"

// errForeignNotify means config.toml already runs another notify program. Codex takes only one,
// so motty-host leaves it alone and tells the user how to chain it.
var errForeignNotify = errors.New("Codex already has a notify program")

func codexNotifyLine(bin string) string {
	quoted := func(s string) string {
		b, _ := marshalCompact(s) // a JSON string is a valid TOML basic string
		return string(b)
	}
	return fmt.Sprintf("notify = [%s, %s, %s]", quoted(bin), quoted("hook"), quoted("codex"))
}

// firstTable is the index of the first [table] header line, or len(lines). Lines inside a
// multi-line array value are skipped, even if they start with "[".
func firstTable(lines []string) int {
	depth := 0
	for i, line := range lines {
		if depth <= 0 && strings.HasPrefix(strings.TrimSpace(line), "[") {
			return i
		}
		depth += bracketDepth(line)
	}
	return len(lines)
}

// notifyRange finds the top-level `notify = ...` assignment: its first and last line (inclusive),
// or -1. Top level means before the first [table] header. A multi-line array ends where its
// brackets balance.
func notifyRange(lines []string) (int, int) {
	end := firstTable(lines)
	depth := 0
	for i := 0; i < end; i++ {
		line := lines[i]
		key, _, found := strings.Cut(strings.TrimSpace(line), "=")
		if depth <= 0 && found && strings.TrimSpace(key) == "notify" {
			d := 0
			for j := i; j < len(lines); j++ {
				d += bracketDepth(lines[j])
				if d <= 0 {
					return i, j
				}
			}
			return i, len(lines) - 1
		}
		depth += bracketDepth(line)
	}
	return -1, -1
}

// bracketDepth counts [ minus ] outside strings and comments.
func bracketDepth(line string) int {
	depth := 0
	var quote rune
	escaped := false
	for _, r := range line {
		switch {
		case quote != 0:
			if escaped {
				escaped = false
			} else if r == '\\' && quote == '"' {
				escaped = true
			} else if r == quote {
				quote = 0
			}
		case r == '"' || r == '\'':
			quote = r
		case r == '#':
			return depth
		case r == '[':
			depth++
		case r == ']':
			depth--
		}
	}
	return depth
}

func isMottyNotify(lines []string, start, end int) bool {
	return strings.Contains(strings.Join(lines[start:end+1], "\n"), "motty-host")
}

// mergeCodexConfig returns config.toml with motty-host's notify set (install) or removed (bin == "").
func mergeCodexConfig(data string, bin string) (string, error) {
	lines := strings.Split(data, "\n")
	start, end := notifyRange(lines)
	if start >= 0 && !isMottyNotify(lines, start, end) {
		if bin == "" {
			return data, nil
		}
		return "", errForeignNotify
	}
	if start >= 0 {
		// Drop ours, the marker comment above it and a blank line it leaves doubled.
		if start > 0 && strings.TrimSpace(lines[start-1]) == codexMarker {
			start--
		}
		lines = append(lines[:start:start], lines[end+1:]...)
		if start < len(lines) && isBlank(lines[start]) && (start == 0 || isBlank(lines[start-1])) {
			lines = append(lines[:start:start], lines[start+1:]...)
		}
	}
	if bin != "" {
		// Top-level keys go before the first [table]; a new key after a header would belong to it.
		insert := firstTable(lines)
		before, after := lines[:insert:insert], lines[insert:]
		for len(before) > 0 && isBlank(before[len(before)-1]) {
			before = before[:len(before)-1]
		}
		var block []string
		if len(before) > 0 {
			block = append(block, "")
		}
		block = append(block, codexMarker, codexNotifyLine(bin))
		if len(after) > 0 && !(len(after) == 1 && after[0] == "") {
			block = append(block, "")
		}
		lines = append(append(before, block...), after...)
	}
	result := strings.Join(lines, "\n")
	if result != "" && !strings.HasSuffix(result, "\n") {
		result += "\n"
	}
	return result, nil
}

func isBlank(line string) bool { return strings.TrimSpace(line) == "" }

// hasCodexNotify tells whether config.toml runs motty-host as its notify program.
func hasCodexNotify(data string) bool {
	lines := strings.Split(data, "\n")
	start, end := notifyRange(lines)
	return start >= 0 && isMottyNotify(lines, start, end)
}
