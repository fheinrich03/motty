package main

import (
	"bufio"
	"bytes"
	"encoding/json"
	"errors"
	"io"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"unicode/utf8"
)

// Claude Code keeps each session as JSON lines in ~/.claude/projects/<project>/<session-id>.jsonl
// (Claude Code 2.1, checked against real files on 31.12.2026). The format is not documented as
// stable, so only the parts that follow the Messages API are read: top-level "user", "assistant"
// and "system" lines and their message content blocks (text, thinking, tool_use, tool_result,
// image). Everything else (api-request blobs, attachments, snapshots, modes) is skipped, except
// the title and permission mode lines.

// Limits keep one chat page small on a phone connection.
const (
	maxTextRunes    = 16000
	maxOutputRunes  = 4000
	maxOutputLines  = 80
	maxDiffLines    = 120
	maxTargetRunes  = 300
	transcriptChunk = 8 << 20 // bytes read for a tail or an earlier page
	defaultChatSize = 200     // items in a tail or an earlier page
)

// ChatItem is one entry of `motty-host chat`. A tool call is a tool_use item followed, often in a
// later page, by a tool_result item with the same tool_use_id; the app merges them into one card.
type ChatItem struct {
	ID        string     `json:"id"`
	Kind      string     `json:"kind"` // user, assistant, thinking, tool_use, tool_result, marker
	Time      string     `json:"time,omitempty"`
	Text      string     `json:"text,omitempty"`
	Images    int        `json:"images,omitempty"`
	ToolUseID string     `json:"tool_use_id,omitempty"`
	Name      string     `json:"name,omitempty"`
	Target    string     `json:"target,omitempty"`
	Detail    string     `json:"detail,omitempty"`
	Todos     []chatTodo `json:"todos,omitempty"`
	IsError   bool       `json:"is_error,omitempty"`
	Output    string     `json:"output,omitempty"`
	Summary   string     `json:"summary,omitempty"`
	Diff      []string   `json:"diff,omitempty"`
	Truncated bool       `json:"truncated,omitempty"`
}

type chatTodo struct {
	Text   string `json:"text"`
	Status string `json:"status"` // pending, in_progress, completed
}

// transcriptMeta is what the header shows, taken from the lines read.
type transcriptMeta struct {
	Title          string
	Model          string
	Branch         string
	PermissionMode string
}

// transcriptPage is the result of reading one byte range of a transcript.
type transcriptPage struct {
	Items []ChatItem
	Meta  transcriptMeta
	// Start is the offset of the first line the items come from, End the offset after the last
	// complete line read.
	Start, End int64
	// Unresolved holds tool_use items without a tool_result in this page, oldest first.
	Unresolved []ChatItem
}

// transcriptLine holds the fields motty-host reads from one line.
type transcriptLine struct {
	Type             string          `json:"type"`
	Subtype          string          `json:"subtype"`
	UUID             string          `json:"uuid"`
	Timestamp        string          `json:"timestamp"`
	IsMeta           bool            `json:"isMeta"`
	IsSidechain      bool            `json:"isSidechain"`
	IsCompactSummary bool            `json:"isCompactSummary"`
	GitBranch        string          `json:"gitBranch"`
	Cwd              string          `json:"cwd"`
	Content          json.RawMessage `json:"content"` // system lines
	Message          *struct {
		Model   string          `json:"model"`
		Content json.RawMessage `json:"content"`
	} `json:"message"`
	ToolUseResult  json.RawMessage `json:"toolUseResult"`
	AITitle        string          `json:"aiTitle"`
	CustomTitle    string          `json:"customTitle"`
	PermissionMode string          `json:"permissionMode"`
	Attachment     *struct {
		Type        string          `json:"type"`
		Prompt      json.RawMessage `json:"prompt"`
		CommandMode string          `json:"commandMode"`
	} `json:"attachment"`
}

type contentBlock struct {
	Type      string          `json:"type"`
	Text      string          `json:"text"`
	Thinking  string          `json:"thinking"`
	ID        string          `json:"id"`
	Name      string          `json:"name"`
	Input     json.RawMessage `json:"input"`
	ToolUseID string          `json:"tool_use_id"`
	Content   json.RawMessage `json:"content"`
	IsError   bool            `json:"is_error"`
}

// lineItems remembers which items each line produced, so a page can be cut at a line boundary.
type lineItems struct {
	offset int64
	count  int
}

type normalizer struct {
	thinking bool
	page     *transcriptPage
	cwd      string
	lines    []lineItems
	results  map[string]bool
}

func (n *normalizer) line(data []byte, offset int64) {
	before := len(n.page.Items)
	n.parse(data)
	if added := len(n.page.Items) - before; added > 0 {
		n.lines = append(n.lines, lineItems{offset, added})
	}
}

func (n *normalizer) parse(data []byte) {
	var line transcriptLine
	if json.Unmarshal(data, &line) != nil {
		return
	}
	meta := &n.page.Meta
	switch line.Type {
	case "ai-title":
		if meta.Title == "" || line.AITitle != "" {
			meta.Title = orDefault(line.AITitle, meta.Title)
		}
		return
	case "custom-title":
		meta.Title = orDefault(line.CustomTitle, meta.Title)
		return
	case "permission-mode":
		meta.PermissionMode = orDefault(line.PermissionMode, meta.PermissionMode)
		return
	case "system":
		if line.Subtype == "compact_boundary" {
			n.add(ChatItem{ID: line.UUID, Kind: "marker", Time: line.Timestamp, Text: "Conversation compacted"})
		}
		return
	case "attachment":
		// What the user typed while Claude was working, delivered into the running turn.
		if line.Attachment != nil && line.Attachment.Type == "queued_command" && !line.IsSidechain && !line.IsMeta {
			var prompt string
			if json.Unmarshal(line.Attachment.Prompt, &prompt) == nil && line.Attachment.CommandMode != "bash" {
				n.userText(line, blockID(line.UUID, 0), prompt, 0)
			}
		}
		return
	case "user", "assistant":
	default:
		return
	}
	if line.IsSidechain || line.Message == nil {
		return
	}
	if line.GitBranch != "" {
		meta.Branch = line.GitBranch
	}
	if line.Cwd != "" {
		n.cwd = line.Cwd
	}
	if line.Type == "assistant" {
		if line.Message.Model != "" && line.Message.Model != "<synthetic>" {
			meta.Model = line.Message.Model
		}
		n.assistant(line)
		return
	}
	// The summary that replaces the history after /compact, and injected context, are not the
	// user's own words.
	if line.IsMeta || line.IsCompactSummary {
		return
	}
	n.user(line)
}

func (n *normalizer) add(item ChatItem) {
	n.page.Items = append(n.page.Items, item)
}

func (n *normalizer) assistant(line transcriptLine) {
	blocks := parseBlocks(line.Message.Content)
	for i, block := range blocks {
		id := blockID(line.UUID, i)
		switch block.Type {
		case "text":
			if strings.TrimSpace(block.Text) == "" {
				continue
			}
			text, cut := limitRunes(block.Text, maxTextRunes)
			n.add(ChatItem{ID: id, Kind: "assistant", Time: line.Timestamp, Text: text, Truncated: cut})
		case "thinking":
			// Claude Code often stores only the signature; empty thinking says nothing.
			if !n.thinking || strings.TrimSpace(block.Thinking) == "" {
				continue
			}
			text, cut := limitRunes(block.Thinking, maxTextRunes)
			n.add(ChatItem{ID: id, Kind: "thinking", Time: line.Timestamp, Text: text, Truncated: cut})
		case "tool_use":
			item := toolUseItem(block, n.cwd)
			item.ID = id
			item.Time = line.Timestamp
			n.add(item)
		}
	}
}

func (n *normalizer) user(line transcriptLine) {
	content := line.Message.Content
	var text string
	if json.Unmarshal(content, &text) == nil {
		n.userText(line, blockID(line.UUID, 0), text, 0)
		return
	}
	blocks := parseBlocks(content)
	images := 0
	for _, block := range blocks {
		if block.Type == "image" {
			images++
		}
	}
	// Every text block is a prompt of its own: prompts sent in a row before Claude answered can
	// arrive as several blocks of one entry, and they stay separate messages like in Claude Code.
	promptsAdded := 0
	for i, block := range blocks {
		switch block.Type {
		case "text":
			// The images belong to the first prompt.
			promptImages := 0
			if promptsAdded == 0 {
				promptImages = images
			}
			before := len(n.page.Items)
			n.userText(line, blockID(line.UUID, i), block.Text, promptImages)
			if len(n.page.Items) > before {
				promptsAdded++
			}
		case "tool_result":
			item := toolResultItem(block, line.ToolUseResult)
			item.ID = blockID(line.UUID, i)
			item.Time = line.Timestamp
			if n.results == nil {
				n.results = map[string]bool{}
			}
			n.results[item.ToolUseID] = true
			n.add(item)
		}
	}
	if promptsAdded == 0 && images > 0 {
		n.userText(line, blockID(line.UUID, 0), "", images)
	}
}

// userText adds a prompt, or a marker for an interrupt; slash-command wrappers and their output
// are left out.
func (n *normalizer) userText(line transcriptLine, id, text string, images int) {
	trimmed := strings.TrimSpace(text)
	switch {
	case strings.HasPrefix(trimmed, "[Request interrupted by user"):
		n.add(ChatItem{ID: id, Kind: "marker", Time: line.Timestamp, Text: "Interrupted"})
		return
	case strings.HasPrefix(trimmed, "<command-name>"):
		if name := between(trimmed, "<command-name>", "</command-name>"); name != "" {
			args := strings.TrimSpace(between(trimmed, "<command-args>", "</command-args>"))
			n.add(ChatItem{ID: id, Kind: "user", Time: line.Timestamp, Text: strings.TrimSpace(name + " " + args)})
		}
		return
	case strings.HasPrefix(trimmed, "<local-command-"), strings.HasPrefix(trimmed, "<bash-"),
		strings.HasPrefix(trimmed, "<system-reminder>"), strings.HasPrefix(trimmed, "<task-notification>"):
		return
	}
	if trimmed == "" && images == 0 {
		return
	}
	limited, cut := limitRunes(trimmed, maxTextRunes)
	n.add(ChatItem{ID: id, Kind: "user", Time: line.Timestamp, Text: limited, Images: images, Truncated: cut})
}

func parseBlocks(raw json.RawMessage) []contentBlock {
	var blocks []contentBlock
	if json.Unmarshal(raw, &blocks) != nil {
		return nil
	}
	return blocks
}

func blockID(uuid string, index int) string {
	return uuid + "#" + strconv.Itoa(index)
}

// toolInput is the union of the input fields of Claude Code's built-in tools that the card shows.
type toolInput struct {
	Command      string `json:"command"`
	Description  string `json:"description"`
	FilePath     string `json:"file_path"`
	NotebookPath string `json:"notebook_path"`
	Path         string `json:"path"`
	Pattern      string `json:"pattern"`
	Glob         string `json:"glob"`
	URL          string `json:"url"`
	Query        string `json:"query"`
	Prompt       string `json:"prompt"`
	Skill        string `json:"skill"`
	Subject      string `json:"subject"`
	OldString    string `json:"old_string"`
	NewString    string `json:"new_string"`
	Content      string `json:"content"`
	Edits        []struct {
		OldString string `json:"old_string"`
		NewString string `json:"new_string"`
	} `json:"edits"`
	Todos []struct {
		Content string `json:"content"`
		Status  string `json:"status"`
	} `json:"todos"`
}

func toolUseItem(block contentBlock, cwd string) ChatItem {
	item := ChatItem{Kind: "tool_use", ToolUseID: block.ID, Name: block.Name}
	var in toolInput
	_ = json.Unmarshal(block.Input, &in)
	path := relativePath(orDefault(in.FilePath, in.NotebookPath), cwd)
	switch block.Name {
	case "Bash":
		item.Target = firstLine(in.Command)
		item.Detail = in.Description
		if strings.Contains(in.Command, "\n") {
			item.Output, item.Truncated = limitOutput(in.Command)
		}
	case "Read", "NotebookEdit", "NotebookRead":
		item.Target = path
	case "Edit":
		item.Target = path
		item.Diff = lineDiff(in.OldString, in.NewString)
	case "MultiEdit":
		item.Target = path
		for _, edit := range in.Edits {
			item.Diff = append(item.Diff, lineDiff(edit.OldString, edit.NewString)...)
		}
	case "Write":
		item.Target = path
		for _, l := range splitLines(in.Content) {
			item.Diff = append(item.Diff, "+"+l)
		}
	case "Grep", "Glob":
		item.Target = in.Pattern
		if where := relativePath(orDefault(in.Path, in.Glob), cwd); where != "" {
			item.Detail = where
		}
	case "WebFetch":
		item.Target = in.URL
	case "WebSearch":
		item.Target = in.Query
	case "Task", "Agent":
		item.Target = in.Description
		item.Detail = firstLine(in.Prompt)
	case "TodoWrite":
		for _, todo := range in.Todos {
			item.Todos = append(item.Todos, chatTodo{Text: todo.Content, Status: todo.Status})
		}
	case "Skill":
		item.Target = in.Skill
	default:
		item.Target = firstStringField(block.Input)
	}
	item.Target, _ = limitRunes(item.Target, maxTargetRunes)
	item.Detail, _ = limitRunes(item.Detail, maxTargetRunes)
	if len(item.Diff) > maxDiffLines {
		item.Diff = item.Diff[:maxDiffLines]
		item.Truncated = true
	}
	return item
}

// toolResult is the part of a line's toolUseResult the cards use.
type toolResult struct {
	Stdout          string `json:"stdout"`
	Stderr          string `json:"stderr"`
	Interrupted     bool   `json:"interrupted"`
	StructuredPatch []struct {
		Lines []string `json:"lines"`
	} `json:"structuredPatch"`
	File *struct {
		NumLines   int `json:"numLines"`
		TotalLines int `json:"totalLines"`
	} `json:"file"`
	NumFiles  int      `json:"numFiles"`
	NumLines  int      `json:"numLines"`
	Type      string   `json:"type"`
	Content   string   `json:"content"`
	FilePath  string   `json:"filePath"`
	Filenames []string `json:"filenames"`
}

func toolResultItem(block contentBlock, raw json.RawMessage) ChatItem {
	item := ChatItem{Kind: "tool_result", ToolUseID: block.ToolUseID, IsError: block.IsError}
	output := resultText(block.Content)
	item.Output, item.Truncated = limitOutput(output)
	var result toolResult
	if len(raw) > 0 && raw[0] == '{' && json.Unmarshal(raw, &result) == nil {
		added, removed := 0, 0
		for _, hunk := range result.StructuredPatch {
			for _, l := range hunk.Lines {
				switch {
				case strings.HasPrefix(l, "+"):
					added++
				case strings.HasPrefix(l, "-"):
					removed++
				}
				if len(item.Diff) < maxDiffLines {
					item.Diff = append(item.Diff, l)
				} else {
					item.Truncated = true
				}
			}
		}
		switch {
		case len(result.StructuredPatch) > 0:
			item.Summary = "+" + strconv.Itoa(added) + " −" + strconv.Itoa(removed)
			// The patch says it all; the tool's text is only a confirmation.
			item.Output = ""
		case result.File != nil && result.File.NumLines > 0:
			item.Summary = "Read " + strconv.Itoa(result.File.NumLines) + " lines"
			// The file content is long and the phone opens files elsewhere.
			item.Output = ""
		case result.Type == "create":
			item.Summary = "Wrote " + strconv.Itoa(len(splitLines(result.Content))) + " lines"
			item.Output = ""
		case result.Interrupted:
			item.Summary = "Interrupted"
		case result.NumFiles > 0:
			item.Summary = "Found " + strconv.Itoa(result.NumFiles) + " files"
		}
	}
	if item.IsError && strings.HasPrefix(output, "The user doesn't want to proceed") {
		item.Summary = "Denied"
		item.Output = ""
	}
	if item.IsError && item.Summary == "" {
		item.Summary = "Error"
	}
	return item
}

// resultText flattens a tool_result's content (a string or text blocks; images are counted).
func resultText(raw json.RawMessage) string {
	var text string
	if json.Unmarshal(raw, &text) == nil {
		return text
	}
	var parts []string
	images := 0
	for _, block := range parseBlocks(raw) {
		switch block.Type {
		case "text":
			parts = append(parts, block.Text)
		case "image":
			images++
		}
	}
	if images > 0 {
		parts = append(parts, "["+strconv.Itoa(images)+" image(s)]")
	}
	return strings.Join(parts, "\n")
}

// lineDiff is a plain before/after diff of an edit: every old line removed, every new one added.
func lineDiff(old, new string) []string {
	var diff []string
	for _, l := range splitLines(old) {
		diff = append(diff, "-"+l)
	}
	for _, l := range splitLines(new) {
		diff = append(diff, "+"+l)
	}
	return diff
}

func splitLines(s string) []string {
	s = strings.TrimSuffix(s, "\n")
	if s == "" {
		return nil
	}
	return strings.Split(s, "\n")
}

func firstLine(s string) string {
	s = strings.TrimSpace(s)
	if i := strings.IndexByte(s, '\n'); i >= 0 {
		return s[:i] + " …"
	}
	return s
}

// firstStringField shows something for tools motty does not know: the first string input.
func firstStringField(raw json.RawMessage) string {
	members, err := parseObject(raw)
	if err != nil {
		return ""
	}
	for _, m := range members {
		var s string
		if json.Unmarshal(m.value, &s) == nil && strings.TrimSpace(s) != "" {
			return firstLine(s)
		}
	}
	return ""
}

func relativePath(path, cwd string) string {
	if path == "" || cwd == "" {
		return path
	}
	if rel, err := filepath.Rel(cwd, path); err == nil && !strings.HasPrefix(rel, "..") {
		return rel
	}
	return path
}

func between(s, start, end string) string {
	i := strings.Index(s, start)
	if i < 0 {
		return ""
	}
	rest := s[i+len(start):]
	j := strings.Index(rest, end)
	if j < 0 {
		return ""
	}
	return rest[:j]
}

// limitRunes cuts s to at most max runes, reporting whether it did.
func limitRunes(s string, max int) (string, bool) {
	if utf8.RuneCountInString(s) <= max {
		return s, false
	}
	return string([]rune(s)[:max]) + "…", true
}

// limitOutput keeps the first lines of a tool's output.
func limitOutput(s string) (string, bool) {
	s = strings.TrimRight(s, "\n")
	cut := false
	if lines := strings.Split(s, "\n"); len(lines) > maxOutputLines {
		s = strings.Join(lines[:maxOutputLines], "\n")
		cut = true
	}
	s, runesCut := limitRunes(s, maxOutputRunes)
	return s, cut || runesCut
}

// keepLastItems cuts a page to about limit items at a line boundary, so an item id never shows up
// half in one page and half in the next. Start moves to the first kept line.
func (n *normalizer) keepLastItems(limit int) {
	page := n.page
	if limit <= 0 || len(page.Items) <= limit {
		return
	}
	kept := 0
	i := len(n.lines)
	for i > 0 && kept < limit {
		i--
		kept += n.lines[i].count
	}
	page.Items = page.Items[len(page.Items)-kept:]
	page.Start = n.lines[i].offset
}

// unresolved lists the page's tool calls that have no result yet.
func (n *normalizer) unresolved() []ChatItem {
	var open []ChatItem
	for _, item := range n.page.Items {
		if item.Kind == "tool_use" && !n.results[item.ToolUseID] {
			open = append(open, item)
		}
	}
	return open
}

// readTranscript reads one page: the tail (after < 0 and before < 0), what was appended after an
// offset, or the page before an offset.
func readTranscript(path string, after, before int64, limit int, thinking bool) (*transcriptPage, error) {
	info, err := os.Stat(path)
	if err != nil {
		return nil, err
	}
	size := info.Size()
	var from, to int64
	switch {
	case after >= 0:
		if after > size {
			return nil, errCursorPastEnd
		}
		from, to = after, size
	case before >= 0:
		to = min(before, size)
		from = max(0, to-transcriptChunk)
	default:
		to = size
		from = max(0, size-transcriptChunk)
	}
	// A cursor sits at a line start; a tail or an earlier page starts mid-line.
	page, err := readRange(path, from, to, thinking, after < 0, limit)
	if err != nil {
		return nil, err
	}
	return page, nil
}

var errCursorPastEnd = errors.New("cursor past the end of the transcript")

// readRange parses the complete lines in [from, to). With fromMidLine (a tail or an earlier page),
// the line cut by from is dropped and the result is cut to about limit items; a line cut by to is
// always left for the next read.
func readRange(path string, from, to int64, thinking, fromMidLine bool, limit int) (*transcriptPage, error) {
	f, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer f.Close()
	if _, err := f.Seek(from, io.SeekStart); err != nil {
		return nil, err
	}
	reader := bufio.NewReaderSize(io.LimitReader(f, to-from), 256<<10)
	offset := from
	if fromMidLine && from > 0 {
		skipped, err := reader.ReadBytes('\n')
		offset += int64(len(skipped))
		if err != nil {
			return &transcriptPage{Start: to, End: to}, nil
		}
	}
	page := &transcriptPage{Start: offset, End: offset}
	n := &normalizer{thinking: thinking, page: page}
	for {
		line, err := reader.ReadBytes('\n')
		if err != nil {
			break
		}
		n.line(bytes.TrimRight(line, "\r\n"), offset)
		offset += int64(len(line))
		page.End = offset
	}
	page.Unresolved = n.unresolved()
	if fromMidLine {
		n.keepLastItems(limit)
	}
	return page, nil
}
