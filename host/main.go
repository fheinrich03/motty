// motty-host is the host side of motty: it hooks into coding agents, keeps their latest events,
// wakes the motty app through UnifiedPush (ntfy) when an agent in tmux finishes or needs you, and
// answers the app's questions over SSH (`events`, `sessions`, `chat`).
package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"slices"
	"sort"
	"strings"
	"time"
)

// Set at build time with -ldflags "-X main.version=...".
var version = "dev"

// jsonVersion is the version of every JSON document motty-host prints.
const jsonVersion = 1

const usage = `motty-host - agent notifications for the motty Android app

Usage:
  motty-host install [--agents claude,codex,opencode] [--bin PATH]
  motty-host uninstall [--agents ...]
  motty-host status [--json]
  motty-host sessions [--json]
  motty-host events [--after ID] [--limit N]
  motty-host chat (--pane ID | --tmux-session NAME | --herdr SESSION [--pane ID]) [--after CURSOR | --before CURSOR] [--limit N] [--thinking]
  motty-host send --pane ID [--herdr SESSION] [--no-enter] [--attach PATH]...   (text on stdin)
  motty-host upload --name NAME [--max-bytes N]   (the file on stdin; prints its path on the host)
  motty-host keys --pane ID [--herdr SESSION] KEY...
  motty-host approve --pane ID [--herdr SESSION] (yes | no)
  motty-host answer [--json] REQUEST_ID (allow | deny)
  motty-host focus --pane PANE [--json]
  motty-host focus --herdr SESSION (--workspace ID | --tab ID | --pane ID) [--json]
  motty-host close (--pane PANE | --herdr SESSION (--workspace ID | --tab ID | --pane ID)) [--json]
  motty-host kill (--tmux-session NAME | --herdr SESSION) [--json]
  motty-host rename --name NEW (--tmux-session NAME | --herdr SESSION (--workspace ID | --tab ID | --pane ID)) [--json]
  motty-host new (--tmux-session NAME | --herdr SESSION [--workspace ID]) [--name LABEL] [--json]
  motty-host pair [--address ADDR] [--port N] [--user USER] [--ttl 10m] [--text]
  motty-host pair [--name NAME] [--json] ENDPOINT
  motty-host unpair (ENDPOINT | --all)
  motty-host test
  motty-host update [--check] [--unstable | --select | TAG]
  motty-host hook (claude | codex | opencode) [ARGS...]
  motty-host version

Add this machine to motty: run motty-host pair and scan the code in the app (Add host ›
Pair with a QR code). Push pairing is done by the app: open Push and enable a host.
motty-host update installs the latest stable release in place (--unstable: the newest
snapshot, --select: pick one). See host/README.md.
`

func main() {
	os.Exit(run(os.Args[1:], os.Stdin, os.Stdout, os.Stderr))
}

func run(args []string, stdin io.Reader, stdout, stderr io.Writer) int {
	if len(args) == 0 {
		fmt.Fprint(stderr, usage)
		return 2
	}
	e, err := currentEnv()
	if err != nil {
		fmt.Fprintln(stderr, "motty-host:", err)
		return 1
	}
	a := &app{env: e, stdin: stdin, stdout: stdout, stderr: stderr, now: time.Now}
	command, rest := args[0], args[1:]
	if command == "hook" {
		// Hooks never fail the agent: no output, exit 0 (exit 2 would keep Claude Code running).
		a.hook(rest)
		return 0
	}
	commands := map[string]func([]string) error{
		"install":     a.install,
		"uninstall":   a.uninstall,
		"status":      a.status,
		"sessions":    a.sessions,
		"events":      a.events,
		"chat":        a.chat,
		"send":        a.send,
		"upload":      a.upload,
		"keys":        a.keys,
		"approve":     a.approve,
		"answer":      a.answer,
		"focus":       a.focus,
		"close":       a.close,
		"kill":        a.kill,
		"rename":      a.rename,
		"new":         a.newIn,
		"pair":        a.pair,
		"pair-accept": a.pairAccept,
		"unpair":      a.unpair,
		"test":        a.test,
		"update":      a.update,
		"version":     func([]string) error { fmt.Fprintln(stdout, "motty-host", version); return nil },
	}
	fn, ok := commands[command]
	if !ok {
		if command == "help" || command == "-h" || command == "--help" {
			fmt.Fprint(stdout, usage)
			return 0
		}
		fmt.Fprintf(stderr, "motty-host: unknown command %q\n\n%s", command, usage)
		return 2
	}
	if err := fn(rest); err != nil {
		if errors.Is(err, flag.ErrHelp) {
			return 2
		}
		fmt.Fprintln(stderr, "motty-host:", err)
		return 1
	}
	return 0
}

type app struct {
	env    *env
	stdin  io.Reader
	stdout io.Writer
	stderr io.Writer
	now    func() time.Time
}

func (a *app) store() *store { return &store{dir: a.env.stateDir(), now: a.now} }

func (a *app) flags(name string) *flag.FlagSet {
	fs := flag.NewFlagSet("motty-host "+name, flag.ContinueOnError)
	fs.SetOutput(a.stderr)
	return fs
}

func (a *app) printJSON(v any) error {
	data, err := marshalIndent(v)
	if err != nil {
		return err
	}
	_, err = a.stdout.Write(append(data, '\n'))
	return err
}

func hostname() string {
	name, _ := os.Hostname()
	return name
}

// --- hook ---

func (a *app) hook(args []string) {
	if len(args) == 0 {
		return
	}
	agent, rest := args[0], args[1:]
	var (
		ev Event
		ok bool
	)
	switch agent {
	case "claude":
		data, _ := io.ReadAll(io.LimitReader(a.stdin, 4<<20))
		ev, ok = parseClaude(data)
	case "codex":
		ev, ok = parseCodex(rest)
	case "opencode":
		ev, ok = parseOpencode(rest)
	}
	if !ok {
		return
	}
	var screen func() (string, error)
	where := ""
	if h := findHerdr(a.env); inHerdrPane(a.env) {
		place, ok := locateHerdrAgent(a.env, h)
		if !ok {
			a.log("%s %s: herdr pane not found, ignored", agent, ev.Category)
			return
		}
		ev.Herdr = &place
		where = "herdr " + place.Session
		screen = func() (string, error) { return h.readPane(place.Session, place.Pane) }
	} else {
		tmux := findTmux(a.env)
		place, inTmux := locateAgent(a.env, tmux, agent, ev.Cwd)
		if !inTmux {
			// The app could not open the session, so there is nothing to push.
			a.log("%s %s: not in tmux or herdr, ignored", agent, ev.Category)
			return
		}
		ev.Tmux = place
		where = place.Session
		screen = func() (string, error) { return tmux.capture(place.Pane) }
	}
	added, err := a.store().record(ev)
	if err != nil {
		a.log("%s %s: %v", agent, ev.Category, err)
		return
	}
	if added {
		a.signal(fmt.Sprintf("%s %s in %s", agent, ev.Category, where))
	}
	if ev.Approval != nil {
		a.awaitDecision(ev, screen)
	}
}

func (a *app) signal(what string) {
	cfg, err := loadConfig(a.env)
	if err != nil {
		a.log("%s: %v", what, err)
		return
	}
	if len(cfg.Endpoints) == 0 {
		a.log("%s: no phone paired", what)
		return
	}
	errs := sendSignal(newHTTPClient(), cfg.Endpoints)
	for _, err := range errs {
		a.log("%s: signal failed: %v", what, err)
	}
	a.log("%s: signalled %d of %d endpoints", what, len(cfg.Endpoints)-len(errs), len(cfg.Endpoints))
}

const maxLogBytes = 256 << 10

// log appends a line to hook.log in the state dir, keeping the file small.
func (a *app) log(format string, args ...any) {
	path := filepath.Join(a.env.stateDir(), "hook.log")
	if err := os.MkdirAll(a.env.stateDir(), 0o700); err != nil {
		return
	}
	if info, err := os.Stat(path); err == nil && info.Size() > maxLogBytes {
		if data, err := os.ReadFile(path); err == nil {
			os.WriteFile(path, data[len(data)/2:], 0o600)
		}
	}
	f, err := os.OpenFile(path, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0o600)
	if err != nil {
		return
	}
	defer f.Close()
	fmt.Fprintf(f, "%s %s\n", a.now().Format(time.RFC3339), fmt.Sprintf(format, args...))
}

// --- install / uninstall ---

var allAgents = []string{"claude", "codex", "opencode"}

func (a *app) agentFlag(fs *flag.FlagSet) *string {
	return fs.String("agents", "", "comma-separated agents (claude, codex, opencode); default: those installed")
}

// selectAgents parses --agents, or picks the agents whose config directory exists.
func (a *app) selectAgents(value string) ([]string, error) {
	if value != "" {
		agents := strings.Split(value, ",")
		for _, agent := range agents {
			if !slices.Contains(allAgents, agent) {
				return nil, fmt.Errorf("unknown agent %q", agent)
			}
		}
		return agents, nil
	}
	var agents []string
	dirs := map[string]string{
		"claude":   filepath.Dir(a.env.claudeSettings()),
		"codex":    a.env.codexHome,
		"opencode": filepath.Join(a.env.configHome, "opencode"),
	}
	for _, agent := range allAgents {
		if info, err := os.Stat(dirs[agent]); err == nil && info.IsDir() {
			agents = append(agents, agent)
		}
	}
	if len(agents) == 0 {
		return nil, errors.New("found no Claude Code, Codex or OpenCode config; pass --agents")
	}
	return agents, nil
}

func (a *app) install(args []string) error {
	fs := a.flags("install")
	agentsValue := a.agentFlag(fs)
	bin := fs.String("bin", "", "path the hooks call (default: this executable)")
	if err := fs.Parse(args); err != nil {
		return err
	}
	agents, err := a.selectAgents(*agentsValue)
	if err != nil {
		return err
	}
	if *bin == "" {
		if *bin, err = os.Executable(); err != nil {
			return err
		}
	}
	if *bin, err = filepath.Abs(*bin); err != nil {
		return err
	}
	failed := false
	for _, agent := range agents {
		msg, err := a.installAgent(agent, *bin)
		if err != nil {
			failed = true
			fmt.Fprintf(a.stdout, "%-9s not installed: %v\n", agent, err)
			continue
		}
		fmt.Fprintf(a.stdout, "%-9s %s\n", agent, msg)
	}
	fmt.Fprintf(a.stdout, "\nHooks call %s; reinstall if you move it.\n", *bin)
	fmt.Fprintln(a.stdout, "Agents push only when they run inside tmux or herdr.")
	fmt.Fprintln(a.stdout, "Next: in the motty app open Push and enable this host. The app sends its")
	fmt.Fprintln(a.stdout, "UnifiedPush endpoint here over SSH (or run: motty-host pair <endpoint>).")
	if failed {
		return errors.New("some agents were not set up")
	}
	return nil
}

func (a *app) installAgent(agent, bin string) (string, error) {
	switch agent {
	case "claude":
		path := a.env.claudeSettings()
		return a.rewrite(path, 0o644, func(data []byte) ([]byte, error) { return mergeClaudeSettings(data, bin) }, strings.Join(claudeEvents, ", ")+" hooks")
	case "codex":
		path := a.env.codexConfig()
		msg, err := a.rewrite(path, 0o644, func(data []byte) ([]byte, error) {
			out, err := mergeCodexConfig(string(data), bin)
			return []byte(out), err
		}, "notify program")
		if errors.Is(err, errForeignNotify) {
			return "", fmt.Errorf("%s already sets notify, and Codex runs only one program. Keep yours and make it also run:\n            %s hook codex \"$JSON\"   (the JSON is the last argument Codex passes)\n          or replace it with: %s", path, shellQuote(bin), codexNotifyLine(bin))
		}
		return msg, err
	case "opencode":
		path := a.env.opencodePlugin()
		existing, err := readOptional(path)
		if err != nil {
			return "", err
		}
		if existing != nil && !isMottyPlugin(existing) {
			return "", fmt.Errorf("%s: %w", path, errForeignPlugin)
		}
		if err := writeFileAtomic(path, []byte(opencodePlugin(bin)), 0o644); err != nil {
			return "", err
		}
		return "plugin " + path + " (restart OpenCode to load it)", nil
	}
	return "", fmt.Errorf("unknown agent %q", agent)
}

// rewrite applies change to a config file, backing it up first (once) and skipping unchanged files.
func (a *app) rewrite(path string, mode os.FileMode, change func([]byte) ([]byte, error), what string) (string, error) {
	data, err := readOptional(path)
	if err != nil {
		return "", err
	}
	out, err := change(data)
	if err != nil {
		return "", err
	}
	if string(out) == string(data) {
		return what + " already in " + path, nil
	}
	backup, err := backupOnce(path)
	if err != nil {
		return "", err
	}
	if err := writeFileAtomic(path, out, mode); err != nil {
		return "", err
	}
	msg := what + " in " + path
	if backup != "" {
		msg += " (backup: " + backup + ")"
	}
	return msg, nil
}

func (a *app) uninstall(args []string) error {
	fs := a.flags("uninstall")
	agentsValue := fs.String("agents", strings.Join(allAgents, ","), "comma-separated agents")
	if err := fs.Parse(args); err != nil {
		return err
	}
	agents, err := a.selectAgents(*agentsValue)
	if err != nil {
		return err
	}
	for _, agent := range agents {
		var msg string
		switch agent {
		case "claude":
			path := a.env.claudeSettings()
			if data, _ := readOptional(path); data == nil {
				msg = "nothing to remove"
				break
			}
			msg, err = a.rewrite(path, 0o644, func(data []byte) ([]byte, error) { return mergeClaudeSettings(data, "") }, "hooks removed")
		case "codex":
			path := a.env.codexConfig()
			if data, _ := readOptional(path); data == nil {
				msg = "nothing to remove"
				break
			}
			msg, err = a.rewrite(path, 0o644, func(data []byte) ([]byte, error) {
				out, err := mergeCodexConfig(string(data), "")
				return []byte(out), err
			}, "notify removed")
		case "opencode":
			path := a.env.opencodePlugin()
			data, _ := readOptional(path)
			if data == nil || !isMottyPlugin(data) {
				msg = "nothing to remove"
				break
			}
			err = os.Remove(path)
			msg = "removed " + path
		}
		if err != nil {
			fmt.Fprintf(a.stdout, "%-9s %v\n", agent, err)
			continue
		}
		fmt.Fprintf(a.stdout, "%-9s %s\n", agent, msg)
	}
	fmt.Fprintln(a.stdout, "\nPaired phones stay paired; run motty-host unpair --all to forget them.")
	return nil
}

// --- status ---

type statusReport struct {
	Version   int             `json:"version"`
	Helper    string          `json:"helper"`
	Bin       string          `json:"bin"`
	Host      string          `json:"host"`
	Tmux      bool            `json:"tmux"`
	Herdr     bool            `json:"herdr"`
	Agents    map[string]bool `json:"agents"`
	Endpoints []string        `json:"endpoints"`
}

func (a *app) status(args []string) error {
	fs := a.flags("status")
	asJSON := fs.Bool("json", false, "print JSON")
	if err := fs.Parse(args); err != nil {
		return err
	}
	bin, _ := os.Executable()
	report := statusReport{Version: jsonVersion, Helper: version, Bin: bin, Host: hostname(), Tmux: findTmux(a.env) != nil, Herdr: findHerdr(a.env) != nil, Agents: map[string]bool{}, Endpoints: []string{}}
	if data, _ := readOptional(a.env.claudeSettings()); data != nil {
		report.Agents["claude"] = hasClaudeHooks(data)
	} else {
		report.Agents["claude"] = false
	}
	data, _ := readOptional(a.env.codexConfig())
	report.Agents["codex"] = hasCodexNotify(string(data))
	data, _ = readOptional(a.env.opencodePlugin())
	report.Agents["opencode"] = data != nil && isMottyPlugin(data)
	cfg, err := loadConfig(a.env)
	if err != nil {
		return err
	}
	for _, ep := range cfg.Endpoints {
		report.Endpoints = append(report.Endpoints, redact(ep.URL))
	}
	if *asJSON {
		return a.printJSON(report)
	}
	fmt.Fprintf(a.stdout, "motty-host %s at %s\n", version, bin)
	fmt.Fprintf(a.stdout, "tmux: %v\n", report.Tmux)
	fmt.Fprintf(a.stdout, "herdr: %v\n", report.Herdr)
	for _, agent := range allAgents {
		fmt.Fprintf(a.stdout, "%-9s hooks installed: %v\n", agent, report.Agents[agent])
	}
	fmt.Fprintf(a.stdout, "paired phones: %d\n", len(cfg.Endpoints))
	for _, ep := range cfg.Endpoints {
		fmt.Fprintf(a.stdout, "  %s %s\n", redact(ep.URL), ep.Name)
	}
	return nil
}

// --- sessions ---

// sessionAgent is one agent of a session. For herdr agents Workspace is the workspace id, Window
// the tab id and Pane herdr's pane id.
type sessionAgent struct {
	Agent        string           `json:"agent"`
	Status       string           `json:"status"`
	Category     string           `json:"category"`
	AgentSession string           `json:"agent_session,omitempty"`
	Workspace    string           `json:"workspace,omitempty"`
	Window       string           `json:"window"`
	Pane         string           `json:"pane"`
	Cwd          string           `json:"cwd,omitempty"`
	Message      string           `json:"message,omitempty"`
	Updated      string           `json:"updated"`
	Title        string           `json:"title,omitempty"`
	Model        string           `json:"model,omitempty"`
	Prompt       string           `json:"prompt,omitempty"`
	LastReply    string           `json:"last_reply,omitempty"`
	Approval     *sessionApproval `json:"approval,omitempty"`
}

// sessionApproval is a pending approval; answerable means a hook waits for `motty-host answer`.
type sessionApproval struct {
	Approval
	Answerable bool `json:"answerable"`
}

// sessionEntry is a tmux session, or a running herdr session with its workspace tree (then
// Windows counts its workspaces and Attached is always false).
type sessionEntry struct {
	Name        string           `json:"name"`
	Multiplexer string           `json:"multiplexer"`
	Attached    bool             `json:"attached"`
	Windows     int              `json:"windows"`
	Activity    string           `json:"activity,omitempty"`
	Workspaces  []herdrWorkspace `json:"workspaces,omitempty"`
	Agents      []sessionAgent   `json:"agents"`
}

type sessionsReport struct {
	Version  int            `json:"version"`
	Host     string         `json:"host"`
	Tmux     bool           `json:"tmux"`
	Herdr    bool           `json:"herdr"`
	Sessions []sessionEntry `json:"sessions"`
}

func (a *app) sessions(args []string) error {
	fs := a.flags("sessions")
	asJSON := fs.Bool("json", false, "print JSON")
	if err := fs.Parse(args); err != nil {
		return err
	}
	report, err := a.collectSessions()
	if err != nil {
		return err
	}
	if *asJSON {
		return a.printJSON(report)
	}
	if !report.Tmux && !report.Herdr {
		fmt.Fprintln(a.stdout, "neither tmux nor herdr found")
		return nil
	}
	for _, s := range report.Sessions {
		if s.Multiplexer == "herdr" {
			fmt.Fprintf(a.stdout, "herdr %s (%d workspaces)\n", s.Name, s.Windows)
			for _, w := range s.Workspaces {
				fmt.Fprintf(a.stdout, "  %s %s%s\n", w.ID, w.Label, map[bool]string{true: " (focused)"}[w.Focused])
				for _, tab := range w.Tabs {
					fmt.Fprintf(a.stdout, "    %s %s%s, %d panes\n", tab.ID, tab.Label, map[bool]string{true: " (active)"}[tab.Active], len(tab.Panes))
				}
			}
		} else {
			fmt.Fprintf(a.stdout, "%s (%d windows%s)\n", s.Name, s.Windows, map[bool]string{true: ", attached"}[s.Attached])
		}
		for _, ag := range s.Agents {
			fmt.Fprintf(a.stdout, "  %s %s in pane %s: %s\n", ag.Agent, ag.Status, ag.Pane, ag.Message)
		}
	}
	return nil
}

func (a *app) collectSessions() (*sessionsReport, error) {
	report := &sessionsReport{Version: jsonVersion, Host: hostname(), Sessions: []sessionEntry{}}
	statuses, err := a.store().statuses()
	if err != nil {
		return nil, err
	}
	// Newest first: the latest status of a pane wins.
	sort.Slice(statuses, func(i, j int) bool { return statuses[i].Updated > statuses[j].Updated })
	// Not $TMUX's server: list what a fresh `tmux attach` would show.
	if t := a.defaultTmux(); t != nil {
		report.Tmux = true
		entries, err := a.tmuxSessions(t, statuses)
		if err != nil {
			return nil, err
		}
		report.Sessions = append(report.Sessions, entries...)
	}
	if h := findHerdr(a.env); h != nil {
		report.Herdr = true
		report.Sessions = append(report.Sessions, a.herdrSessions(h, statuses)...)
	}
	return report, nil
}

func (a *app) tmuxSessions(t *tmuxClient, statuses []AgentStatus) ([]sessionEntry, error) {
	sessions, err := t.sessions()
	if err != nil {
		return nil, err
	}
	// The pane's current session wins over the recorded one (renames).
	panes := map[string]pane{}
	for _, p := range t.panes() {
		panes[p.Pane] = p
	}
	bySession := map[string][]sessionAgent{}
	seenPane := map[string]bool{}
	for _, st := range statuses {
		p, ok := panes[st.Tmux.Pane]
		if st.Herdr != nil || !ok || seenPane[st.Tmux.Pane] {
			continue
		}
		seenPane[st.Tmux.Pane] = true
		entry := a.sessionAgent(st)
		entry.Window, entry.Pane, entry.Title = p.Window, p.Pane, cleanTitle(p.title)
		bySession[p.Session] = append(bySession[p.Session], entry)
	}
	var entries []sessionEntry
	for _, s := range sessions {
		entry := sessionEntry{Name: s.name, Multiplexer: "tmux", Attached: s.attached, Windows: s.windows, Agents: bySession[s.name]}
		if s.activity > 0 {
			entry.Activity = time.Unix(s.activity, 0).UTC().Format(time.RFC3339)
		}
		if entry.Agents == nil {
			entry.Agents = []sessionAgent{}
		}
		entries = append(entries, entry)
	}
	return entries, nil
}

// herdrSessions lists every running herdr session with its tree. A session herdr cannot answer
// for is left out; it may be stopping.
func (a *app) herdrSessions(h *herdrClient, statuses []AgentStatus) []sessionEntry {
	sessions, err := h.sessions()
	if err != nil {
		return nil
	}
	var entries []sessionEntry
	for _, s := range sessions {
		if !s.Running {
			continue
		}
		workspaces, err := h.tree(s.Name)
		if err != nil {
			continue
		}
		known := statuses
		if panes, err := h.panes(s.Name); err == nil {
			known = a.withObservedClaude(s.Name, panes, statuses)
		}
		// Where each pane is now: workspace and tab change when a pane moves.
		type place struct{ workspace, tab, title string }
		where := map[string]place{}
		for _, w := range workspaces {
			for _, tab := range w.Tabs {
				for _, p := range tab.Panes {
					where[p.ID] = place{w.ID, tab.ID, p.Label}
				}
			}
		}
		agents := []sessionAgent{}
		seenPane := map[string]bool{}
		for _, st := range known {
			if st.Herdr == nil || st.Herdr.Session != s.Name || seenPane[st.Herdr.Pane] {
				continue
			}
			now, ok := where[st.Herdr.Pane]
			if !ok {
				continue
			}
			seenPane[st.Herdr.Pane] = true
			entry := a.sessionAgent(st)
			entry.Workspace, entry.Window, entry.Pane, entry.Title = now.workspace, now.tab, st.Herdr.Pane, cleanTitle(now.title)
			agents = append(agents, entry)
		}
		entries = append(entries, sessionEntry{Name: s.Name, Multiplexer: "herdr", Windows: len(workspaces), Workspaces: workspaces, Agents: agents})
	}
	return entries
}

// sessionAgent is an agent's status as `sessions` reports it, without its place.
func (a *app) sessionAgent(st AgentStatus) sessionAgent {
	entry := sessionAgent{
		Agent: st.Agent, Status: st.Status, Category: st.Category, AgentSession: st.AgentSession,
		Cwd: st.Cwd, Message: st.Message, Updated: st.Updated,
		Model: st.Model, Prompt: st.Prompt, LastReply: st.LastReply,
	}
	if st.Approval != nil && st.Status == statusWaitingApproval {
		if a.store().waiterDied(st.Approval.ID) {
			// Killed without a word: the turn was interrupted at the terminal.
			entry.Status, entry.Category, entry.Message = statusWaitingInput, categoryInputRequired, interruptedMessage
		} else {
			entry.Approval = &sessionApproval{Approval: *st.Approval, Answerable: a.store().liveWaiter(st.Approval.ID) != nil}
		}
	}
	return entry
}

// --- events ---

type eventsReport struct {
	Version int     `json:"version"`
	Host    string  `json:"host"`
	Events  []Event `json:"events"`
}

func (a *app) events(args []string) error {
	fs := a.flags("events")
	fs.Bool("json", true, "print JSON (always on)")
	after := fs.String("after", "", "only events with a larger ID")
	limit := fs.Int("limit", 20, "at most this many of the newest events")
	if err := fs.Parse(args); err != nil {
		return err
	}
	events, err := a.store().eventsAfter(*after, *limit)
	if err != nil {
		return err
	}
	return a.printJSON(eventsReport{Version: jsonVersion, Host: hostname(), Events: events})
}

// --- pair / unpair / test ---

type pairReport struct {
	Version   int    `json:"version"`
	Helper    string `json:"helper"`
	Bin       string `json:"bin"`
	Added     bool   `json:"added"`
	LastEvent string `json:"last_event"`
}

// pair without an endpoint shows a QR code to add this host to the app (pairing.go); with one, it
// registers the app's push endpoint, as the app does when push is enabled.
func (a *app) pair(args []string) error {
	if len(args) == 0 || !strings.Contains(args[len(args)-1], "://") {
		return a.pairQR(args)
	}
	fs := a.flags("pair")
	name := fs.String("name", "", "a label for the phone")
	asJSON := fs.Bool("json", false, "print JSON")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() != 1 {
		return errors.New("usage: motty-host pair [--name NAME] [--json] ENDPOINT")
	}
	added, err := pair(a.env, fs.Arg(0), *name, a.now())
	if err != nil {
		return err
	}
	bin, _ := os.Executable()
	events, err := a.store().eventsAfter("", 1)
	if err != nil {
		return err
	}
	report := pairReport{Version: jsonVersion, Helper: version, Bin: bin, Added: added}
	if len(events) > 0 {
		report.LastEvent = events[0].ID
	}
	if *asJSON {
		return a.printJSON(report)
	}
	if added {
		fmt.Fprintf(a.stdout, "Paired %s\n", redact(fs.Arg(0)))
	} else {
		fmt.Fprintf(a.stdout, "Already paired: %s\n", redact(fs.Arg(0)))
	}
	return nil
}

func (a *app) unpair(args []string) error {
	fs := a.flags("unpair")
	all := fs.Bool("all", false, "forget every paired phone")
	if err := fs.Parse(args); err != nil {
		return err
	}
	endpoint := fs.Arg(0)
	if (endpoint == "") == !*all {
		return errors.New("usage: motty-host unpair (ENDPOINT | --all)")
	}
	removed, err := unpair(a.env, endpoint)
	if err != nil {
		return err
	}
	fmt.Fprintf(a.stdout, "Removed %d endpoint(s)\n", removed)
	return nil
}

// test stores a test event and wakes every paired phone, so the whole path can be tried without
// an agent. Run inside tmux, the notification opens that session.
func (a *app) test(args []string) error {
	if err := a.flags("test").Parse(args); err != nil {
		return err
	}
	cwd, _ := os.Getwd()
	ev := Event{Agent: "motty-host", Category: categoryTest, Cwd: cwd, Message: "Test notification from " + hostname()}
	if where, ok := locateAgent(a.env, findTmux(a.env), "motty-host", ""); ok {
		ev.Tmux = where
	}
	if _, err := a.store().record(ev); err != nil {
		return err
	}
	cfg, err := loadConfig(a.env)
	if err != nil {
		return err
	}
	if len(cfg.Endpoints) == 0 {
		return errors.New("no phone paired yet: enable push for this host in the motty app")
	}
	errs := sendSignal(newHTTPClient(), cfg.Endpoints)
	for _, err := range errs {
		fmt.Fprintln(a.stderr, "signal failed:", err)
	}
	fmt.Fprintf(a.stdout, "Signalled %d of %d paired phone(s)\n", len(cfg.Endpoints)-len(errs), len(cfg.Endpoints))
	if len(errs) > 0 {
		return errors.New("some signals failed")
	}
	return nil
}

func marshalIndent(v any) ([]byte, error) {
	compact, err := marshalCompact(v)
	if err != nil {
		return nil, err
	}
	var out bytes.Buffer
	if err := json.Indent(&out, compact, "", "  "); err != nil {
		return nil, err
	}
	return out.Bytes(), nil
}
