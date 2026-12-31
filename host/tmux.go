package main

import (
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"unicode"
)

// tmuxClient runs tmux. SSH exec channels and agent hooks often have a bare PATH, so the binary is
// also looked for in the usual install locations.
type tmuxClient struct {
	bin    string
	socket string // from $TMUX, so a hook talks to the server its agent runs in
}

func findTmux(e *env) *tmuxClient {
	bin, err := exec.LookPath("tmux")
	if err != nil {
		bin = ""
		for _, candidate := range []string{
			"/opt/homebrew/bin/tmux",
			"/usr/local/bin/tmux",
			"/usr/bin/tmux",
			"/opt/local/bin/tmux",
			"/home/linuxbrew/.linuxbrew/bin/tmux",
			filepath.Join(e.home, ".local", "bin", "tmux"),
			filepath.Join(e.home, "bin", "tmux"),
		} {
			if info, err := os.Stat(candidate); err == nil && !info.IsDir() && info.Mode()&0o111 != 0 {
				bin = candidate
				break
			}
		}
	}
	if bin == "" {
		return nil
	}
	t := &tmuxClient{bin: bin}
	// $TMUX is "<socket>,<server pid>,<session index>".
	if value := e.getenv("TMUX"); value != "" {
		t.socket = strings.SplitN(value, ",", 2)[0]
	}
	return t
}

func (t *tmuxClient) run(args ...string) (string, error) {
	if t.socket != "" {
		args = append([]string{"-S", t.socket}, args...)
	}
	out, err := exec.Command(t.bin, args...).Output()
	return strings.TrimRight(string(out), "\n"), err
}

type pane struct {
	Tmux
	pid     int
	command string
	path    string
	title   string
}

// The title comes last: it is set by programs (Claude Code puts its task there) and may hold tabs.
const paneFormat = "#{session_name}\t#{window_index}\t#{pane_id}\t#{pane_pid}\t#{pane_current_command}\t#{pane_current_path}\t#{pane_title}"

func parsePane(line string) (pane, bool) {
	fields := strings.SplitN(line, "\t", 7)
	if len(fields) != 7 {
		return pane{}, false
	}
	pid, _ := strconv.Atoi(fields[3])
	return pane{Tmux: Tmux{Session: fields[0], Window: fields[1], Pane: fields[2]}, pid: pid, command: fields[4], path: fields[5], title: fields[6]}, true
}

// capture returns the visible screen of a pane as plain text.
func (t *tmuxClient) capture(id string) (string, error) {
	return t.run("capture-pane", "-p", "-t", id)
}

// focus makes a pane the active one of its window and the window the current one of its
// session, so attaching the session shows it.
func (t *tmuxClient) focus(id string) error {
	if _, err := t.run("select-window", "-t", id); err != nil {
		return err
	}
	_, err := t.run("select-pane", "-t", id)
	return err
}

// cleanTitle is a pane title without the status glyphs agents put in front (Claude Code's ✳ and
// spinner). tmux's default title, the host name, counts as none.
func cleanTitle(title string) string {
	title = strings.TrimLeftFunc(title, func(r rune) bool { return !unicode.IsLetter(r) && !unicode.IsDigit(r) })
	title = strings.TrimSpace(title)
	if name, err := os.Hostname(); err == nil && (title == name || title == strings.SplitN(name, ".", 2)[0]) {
		return ""
	}
	return title
}

// paneByID describes one pane. -t matters: without it tmux answers for the attached client's pane.
func (t *tmuxClient) paneByID(id string) (pane, bool) {
	out, err := t.run("display-message", "-p", "-t", id, paneFormat)
	if err != nil {
		return pane{}, false
	}
	// display-message does not fail for a missing pane: it prints empty fields.
	p, ok := parsePane(out)
	return p, ok && p.Pane == id
}

func (t *tmuxClient) panes() []pane {
	out, err := t.run("list-panes", "-a", "-F", paneFormat)
	if err != nil {
		return nil
	}
	var result []pane
	for _, line := range strings.Split(out, "\n") {
		if p, ok := parsePane(line); ok {
			result = append(result, p)
		}
	}
	return result
}

type tmuxSession struct {
	name     string
	attached bool
	windows  int
	activity int64
}

func (t *tmuxClient) sessions() ([]tmuxSession, error) {
	out, err := t.run("list-sessions", "-F", "#{session_name}\t#{session_attached}\t#{session_windows}\t#{session_activity}")
	if err != nil {
		// No server running means no sessions.
		if _, ok := err.(*exec.ExitError); ok {
			return nil, nil
		}
		return nil, err
	}
	var result []tmuxSession
	for _, line := range strings.Split(out, "\n") {
		fields := strings.Split(line, "\t")
		if len(fields) != 4 {
			continue
		}
		attached, _ := strconv.Atoi(fields[1])
		windows, _ := strconv.Atoi(fields[2])
		activity, _ := strconv.ParseInt(fields[3], 10, 64)
		result = append(result, tmuxSession{name: fields[0], attached: attached > 0, windows: windows, activity: activity})
	}
	return result, nil
}

// locateAgent finds the tmux pane the calling agent runs in: $TMUX_PANE if the agent passed its
// environment on, else the pane whose shell is an ancestor of this process, else (for agents that
// run hooks from a shared server, like OpenCode) a pane in cwd running a command named like the agent.
func locateAgent(e *env, t *tmuxClient, agent, cwd string) (Tmux, bool) {
	if t == nil {
		return Tmux{}, false
	}
	if id := e.getenv("TMUX_PANE"); id != "" {
		if p, ok := t.paneByID(id); ok {
			return p.Tmux, true
		}
	}
	panes := t.panes()
	byPid := map[int]pane{}
	for _, p := range panes {
		byPid[p.pid] = p
	}
	for pid, depth := os.Getppid(), 0; pid > 1 && depth < 40; pid, depth = parentPid(pid), depth+1 {
		if p, ok := byPid[pid]; ok {
			return p.Tmux, true
		}
	}
	if cwd != "" {
		for _, p := range panes {
			if p.path == cwd && strings.Contains(strings.ToLower(p.command), agent) {
				return p.Tmux, true
			}
		}
	}
	return Tmux{}, false
}

func psPath() string {
	if ps, err := exec.LookPath("ps"); err == nil {
		return ps
	}
	if _, err := os.Stat("/bin/ps"); err == nil {
		return "/bin/ps"
	}
	return "/usr/bin/ps"
}

func parentPid(pid int) int {
	out, err := exec.Command(psPath(), "-o", "ppid=", "-p", strconv.Itoa(pid)).Output()
	if err != nil {
		return 0
	}
	ppid, _ := strconv.Atoi(strings.TrimSpace(string(out)))
	return ppid
}
