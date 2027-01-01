package main

import (
	"bufio"
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"time"
)

// herdrClient runs the herdr CLI (checked against herdr 0.9.5). Every call names its session with
// --session, so a hook inside one herdr session never talks to another by accident.
type herdrClient struct {
	bin string
}

// findHerdr looks for herdr like findTmux looks for tmux; inside a herdr pane $HERDR_BIN_PATH
// names the binary that runs it.
func findHerdr(e *env) *herdrClient {
	candidates := []string{e.getenv("HERDR_BIN_PATH")}
	if bin, err := exec.LookPath("herdr"); err == nil {
		candidates = append(candidates, bin)
	}
	candidates = append(candidates,
		"/opt/homebrew/bin/herdr",
		"/usr/local/bin/herdr",
		"/usr/bin/herdr",
		"/home/linuxbrew/.linuxbrew/bin/herdr",
		filepath.Join(e.home, ".local", "bin", "herdr"),
		filepath.Join(e.home, ".cargo", "bin", "herdr"),
		filepath.Join(e.home, "bin", "herdr"),
	)
	for _, candidate := range candidates {
		if candidate == "" {
			continue
		}
		if info, err := os.Stat(candidate); err == nil && !info.IsDir() && info.Mode()&0o111 != 0 {
			return &herdrClient{bin: candidate}
		}
	}
	return nil
}

// call runs a herdr command in session. herdr prints its answer as JSON on stdout, also for
// errors (`{"error":{"code","message"}}`, exit 1); commands without an answer print errors on
// stderr.
func (h *herdrClient) call(session string, args ...string) ([]byte, error) {
	out, err := exec.Command(h.bin, append([]string{"--session", session}, args...)...).Output()
	if err != nil {
		if message := herdrError(out); message != "" {
			return nil, errors.New(message)
		}
		var exit *exec.ExitError
		if errors.As(err, &exit) {
			if message := herdrError(bytes.TrimSpace(exit.Stderr)); message != "" {
				return nil, errors.New(message)
			}
		}
		return nil, fmt.Errorf("herdr %s: %v", strings.Join(args, " "), err)
	}
	return out, nil
}

const herdrSocketTimeout = 5 * time.Second

// request sends one request to session's API socket, the one herdr's own CLI talks to: a JSON
// line with id, method and params, answered by one JSON line. motty-host writes to panes this
// way rather than through the CLI, which scans every argument for its own options (a prompt
// "--session x" or "--help" would never reach the pane) and takes text as one argv string.
func (h *herdrClient) request(session, method string, params any) error {
	answer, err := h.exchange(session, method, params)
	if err != nil {
		return err
	}
	if message := herdrError(answer); message != "" {
		return errors.New(message)
	}
	return nil
}

// requestResult is request for methods that answer with a result, unpacked into result.
func (h *herdrClient) requestResult(session, method string, params, result any) error {
	answer, err := h.exchange(session, method, params)
	if err != nil {
		return err
	}
	return herdrResult(answer, result)
}

// exchange writes one request line to session's socket and returns the answer line.
func (h *herdrClient) exchange(session, method string, params any) ([]byte, error) {
	socket, err := h.socketPath(session)
	if err != nil {
		return nil, err
	}
	var line bytes.Buffer
	encoder := json.NewEncoder(&line)
	// Prompts are full of < > &; escaped they would grow sixfold.
	encoder.SetEscapeHTML(false)
	if err := encoder.Encode(map[string]any{"id": "motty-host:" + method, "method": method, "params": params}); err != nil {
		return nil, err
	}
	conn, err := net.DialTimeout("unix", socket, herdrSocketTimeout)
	if err != nil {
		return nil, fmt.Errorf("herdr session %s: %v", session, err)
	}
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(herdrSocketTimeout))
	if _, err := conn.Write(line.Bytes()); err != nil {
		return nil, fmt.Errorf("herdr %s: %v", method, err)
	}
	answer, err := bufio.NewReader(conn).ReadBytes('\n')
	if err != nil && len(answer) == 0 {
		return nil, fmt.Errorf("herdr %s: %v", method, err)
	}
	return answer, nil
}

// socketPath is the API socket of a running session, from `session list`.
func (h *herdrClient) socketPath(session string) (string, error) {
	sessions, err := h.sessions()
	if err != nil {
		return "", err
	}
	for _, s := range sessions {
		if s.Name != session {
			continue
		}
		if !s.Running || s.SocketPath == "" {
			return "", fmt.Errorf("herdr session %s is not running", session)
		}
		return s.SocketPath, nil
	}
	return "", fmt.Errorf("herdr session %s not found", session)
}

func herdrError(out []byte) string {
	var answer struct {
		Error struct {
			Message string `json:"message"`
		} `json:"error"`
	}
	if json.Unmarshal(out, &answer) != nil {
		return ""
	}
	return answer.Error.Message
}

// herdr's own rules (session::validate_name and public ids such as w1, w1:t2, w1:p3).
var (
	herdrSessionPattern = regexp.MustCompile(`^[A-Za-z0-9._-]{1,64}$`)
	herdrIDPattern      = regexp.MustCompile(`^[A-Za-z0-9:_-]{1,64}$`)
)

func validHerdrSession(name string) bool {
	return herdrSessionPattern.MatchString(name) && name != "." && name != ".."
}

func validHerdrID(id string) bool { return herdrIDPattern.MatchString(id) }

// Herdr is where an agent runs in herdr: the session and herdr's public ids.
type Herdr struct {
	Session   string `json:"session"`
	Workspace string `json:"workspace"`
	Tab       string `json:"tab"`
	Pane      string `json:"pane"`
}

type herdrSessionInfo struct {
	Name       string `json:"name"`
	Running    bool   `json:"running"`
	SocketPath string `json:"socket_path"`
}

// parseHerdrSessions reads `herdr session list --json`.
func parseHerdrSessions(data []byte) ([]herdrSessionInfo, error) {
	var list struct {
		Sessions []herdrSessionInfo `json:"sessions"`
	}
	if err := json.Unmarshal(data, &list); err != nil {
		return nil, fmt.Errorf("herdr session list: %v", err)
	}
	var valid []herdrSessionInfo
	for _, s := range list.Sessions {
		if validHerdrSession(s.Name) {
			valid = append(valid, s)
		}
	}
	return valid, nil
}

// sessions lists herdr's sessions, running or not; asking does not start a server.
func (h *herdrClient) sessions() ([]herdrSessionInfo, error) {
	out, err := exec.Command(h.bin, "session", "list", "--json").Output()
	if err != nil {
		return nil, fmt.Errorf("herdr session list: %v", err)
	}
	return parseHerdrSessions(out)
}

// herdrWorkspace is one workspace of a herdr session as `motty-host sessions` reports it, with
// its tabs and their panes. Focused is the workspace herdr shows, Active the tab each workspace
// shows, Focused on a pane the one pane that has the focus in the whole session.
type herdrWorkspace struct {
	ID          string     `json:"id"`
	Label       string     `json:"label"`
	Focused     bool       `json:"focused"`
	AgentStatus string     `json:"agent_status,omitempty"`
	Tabs        []herdrTab `json:"tabs"`
}

type herdrTab struct {
	ID          string      `json:"id"`
	Label       string      `json:"label"`
	Active      bool        `json:"active"`
	AgentStatus string      `json:"agent_status,omitempty"`
	Panes       []herdrPane `json:"panes"`
}

type herdrPane struct {
	ID          string `json:"id"`
	Focused     bool   `json:"focused"`
	Label       string `json:"label,omitempty"`
	Agent       string `json:"agent,omitempty"`
	AgentStatus string `json:"agent_status,omitempty"`
	Cwd         string `json:"cwd,omitempty"`
}

// The parts of herdr's workspace, tab and pane info motty uses (api/schema in herdr 0.9.5).
type herdrWorkspaceInfo struct {
	WorkspaceID string `json:"workspace_id"`
	Label       string `json:"label"`
	Focused     bool   `json:"focused"`
	ActiveTabID string `json:"active_tab_id"`
	AgentStatus string `json:"agent_status"`
}

type herdrTabInfo struct {
	TabID       string `json:"tab_id"`
	WorkspaceID string `json:"workspace_id"`
	Label       string `json:"label"`
	AgentStatus string `json:"agent_status"`
}

type herdrPaneInfo struct {
	PaneID       string `json:"pane_id"`
	WorkspaceID  string `json:"workspace_id"`
	TabID        string `json:"tab_id"`
	Focused      bool   `json:"focused"`
	Cwd          string `json:"cwd"`
	Label        string `json:"label"`
	Title        string `json:"title"`
	Agent        string `json:"agent"`
	DisplayAgent string `json:"display_agent"`
	AgentStatus  string `json:"agent_status"`
	// AgentSession is the session herdr learned from the agent's own integration: an id, or the
	// path of its session file. Null for a pane without an agent or before the agent reported one.
	AgentSession *herdrAgentSession `json:"agent_session"`
}

type herdrAgentSession struct {
	Source string `json:"source"`
	Agent  string `json:"agent"`
	Kind   string `json:"kind"`
	Value  string `json:"value"`
}

// herdrResult unpacks herdr's `{"result":{…}}` answer into result.
func herdrResult(data []byte, result any) error {
	var answer struct {
		Result json.RawMessage `json:"result"`
	}
	if err := json.Unmarshal(data, &answer); err != nil {
		return err
	}
	if len(answer.Result) == 0 {
		if message := herdrError(data); message != "" {
			return errors.New(message)
		}
		return errors.New("no result")
	}
	return json.Unmarshal(answer.Result, result)
}

// parseHerdrTree builds the workspace > tab > pane tree from `workspace list`, `tab list` and
// `pane list` (each without --workspace, so they span the whole session), in herdr's order.
func parseHerdrTree(workspaces, tabs, panes []byte) ([]herdrWorkspace, error) {
	var w struct {
		Workspaces []herdrWorkspaceInfo `json:"workspaces"`
	}
	var t struct {
		Tabs []herdrTabInfo `json:"tabs"`
	}
	var p struct {
		Panes []herdrPaneInfo `json:"panes"`
	}
	if err := herdrResult(workspaces, &w); err != nil {
		return nil, fmt.Errorf("herdr workspace list: %v", err)
	}
	if err := herdrResult(tabs, &t); err != nil {
		return nil, fmt.Errorf("herdr tab list: %v", err)
	}
	if err := herdrResult(panes, &p); err != nil {
		return nil, fmt.Errorf("herdr pane list: %v", err)
	}
	panesByTab := map[string][]herdrPane{}
	for _, info := range p.Panes {
		if !validHerdrID(info.PaneID) {
			continue
		}
		pane := herdrPane{
			ID: info.PaneID, Focused: info.Focused, Label: firstNonEmpty(info.Label, info.Title),
			Agent: firstNonEmpty(info.DisplayAgent, info.Agent), AgentStatus: info.AgentStatus, Cwd: info.Cwd,
		}
		panesByTab[info.TabID] = append(panesByTab[info.TabID], pane)
	}
	activeTab := map[string]string{}
	for _, info := range w.Workspaces {
		activeTab[info.WorkspaceID] = info.ActiveTabID
	}
	tabsByWorkspace := map[string][]herdrTab{}
	for _, info := range t.Tabs {
		if !validHerdrID(info.TabID) {
			continue
		}
		tab := herdrTab{
			ID: info.TabID, Label: firstNonEmpty(info.Label, info.TabID), Active: activeTab[info.WorkspaceID] == info.TabID,
			AgentStatus: info.AgentStatus, Panes: panesByTab[info.TabID],
		}
		if tab.Panes == nil {
			tab.Panes = []herdrPane{}
		}
		tabsByWorkspace[info.WorkspaceID] = append(tabsByWorkspace[info.WorkspaceID], tab)
	}
	result := []herdrWorkspace{}
	for _, info := range w.Workspaces {
		if !validHerdrID(info.WorkspaceID) {
			continue
		}
		workspace := herdrWorkspace{
			ID: info.WorkspaceID, Label: firstNonEmpty(info.Label, info.WorkspaceID), Focused: info.Focused,
			AgentStatus: info.AgentStatus, Tabs: tabsByWorkspace[info.WorkspaceID],
		}
		if workspace.Tabs == nil {
			workspace.Tabs = []herdrTab{}
		}
		result = append(result, workspace)
	}
	return result, nil
}

func firstNonEmpty(values ...string) string {
	for _, value := range values {
		if value != "" {
			return value
		}
	}
	return ""
}

// tree reads a running session's workspaces, tabs and panes.
func (h *herdrClient) tree(session string) ([]herdrWorkspace, error) {
	workspaces, err := h.call(session, "workspace", "list")
	if err != nil {
		return nil, err
	}
	tabs, err := h.call(session, "tab", "list")
	if err != nil {
		return nil, err
	}
	panes, err := h.call(session, "pane", "list")
	if err != nil {
		return nil, err
	}
	return parseHerdrTree(workspaces, tabs, panes)
}

// paneInfo is where a pane is now: workspace and tab change when it moves.
func (h *herdrClient) paneInfo(session, pane string) (herdrPaneInfo, error) {
	out, err := h.call(session, "pane", "get", pane)
	if err != nil {
		return herdrPaneInfo{}, err
	}
	var result struct {
		Pane herdrPaneInfo `json:"pane"`
	}
	if err := herdrResult(out, &result); err != nil {
		return herdrPaneInfo{}, err
	}
	return result.Pane, nil
}

// panes lists every pane of a session with where it is now.
func (h *herdrClient) panes(session string) ([]herdrPaneInfo, error) {
	out, err := h.call(session, "pane", "list")
	if err != nil {
		return nil, err
	}
	var result struct {
		Panes []herdrPaneInfo `json:"panes"`
	}
	if err := herdrResult(out, &result); err != nil {
		return nil, fmt.Errorf("herdr pane list: %v", err)
	}
	return result.Panes, nil
}

// readPane returns the visible screen of a pane as plain text.
func (h *herdrClient) readPane(session, pane string) (string, error) {
	out, err := h.call(session, "pane", "read", pane, "--source", "visible")
	return string(out), err
}

// focusWorkspace, focusTab and focusPane select what a client attached to session shows. herdr
// moves every client of the session, the phone's and the desktop's alike.
func (h *herdrClient) focusWorkspace(session, workspace string) error {
	_, err := h.call(session, "workspace", "focus", workspace)
	return err
}

func (h *herdrClient) focusTab(session, tab string) error {
	_, err := h.call(session, "tab", "focus", tab)
	return err
}

// focusPane focuses the pane's tab, then the pane itself if herdr sees an agent in it: its CLI
// focuses other panes only by direction.
func (h *herdrClient) focusPane(session, pane string) error {
	info, err := h.paneInfo(session, pane)
	if err != nil {
		return err
	}
	if err := h.focusTab(session, info.TabID); err != nil {
		return err
	}
	h.call(session, "agent", "focus", pane)
	return nil
}

// inHerdrPane tells whether the calling agent runs in a herdr pane rather than in tmux. A pane of
// one multiplexer started inside the other inherits both environments; then the nearer of the
// two servers among this process's ancestors decides.
func inHerdrPane(e *env) bool {
	if e.getenv("HERDR_PANE_ID") == "" {
		return false
	}
	if e.getenv("TMUX") == "" {
		return true
	}
	for pid, depth := os.Getppid(), 0; pid > 1 && depth < 40; pid, depth = parentPid(pid), depth+1 {
		switch name := filepath.Base(processName(pid)); {
		case strings.HasPrefix(name, "herdr"):
			return true
		case strings.HasPrefix(name, "tmux"):
			return false
		}
	}
	return false
}

func processName(pid int) string {
	out, err := exec.Command(psPath(), "-o", "comm=", "-p", strconv.Itoa(pid)).Output()
	if err != nil {
		return ""
	}
	return strings.TrimSpace(string(out))
}

// locateHerdrAgent finds the herdr pane the calling agent runs in from the variables herdr sets
// in every pane. The session is the one whose socket $HERDR_SOCKET_PATH names; workspace and tab
// are asked from herdr, since the pane may have moved since it started.
func locateHerdrAgent(e *env, h *herdrClient) (Herdr, bool) {
	pane := e.getenv("HERDR_PANE_ID")
	if h == nil || !validHerdrID(pane) {
		return Herdr{}, false
	}
	session := ""
	if socket := e.getenv("HERDR_SOCKET_PATH"); socket != "" {
		if sessions, err := h.sessions(); err == nil {
			for _, s := range sessions {
				if s.SocketPath == socket {
					session = s.Name
					break
				}
			}
		}
	}
	if session == "" {
		session = orDefault(e.getenv("HERDR_SESSION"), "default")
	}
	if !validHerdrSession(session) {
		return Herdr{}, false
	}
	where := Herdr{Session: session, Workspace: e.getenv("HERDR_WORKSPACE_ID"), Tab: e.getenv("HERDR_TAB_ID"), Pane: pane}
	if info, err := h.paneInfo(session, pane); err == nil {
		where.Workspace, where.Tab = info.WorkspaceID, info.TabID
	}
	return where, true
}
