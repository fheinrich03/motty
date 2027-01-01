package main

import (
	"bytes"
	"errors"
	"fmt"
	"os/exec"
	"strings"
	"unicode"
)

// The app's Spaces menu: close, kill, rename and create tmux and herdr sessions, windows,
// workspaces, tabs and panes. Every command prints an actionReport with --json; a refusal is
// ok=false with exit 0, so the app can show the reason.

const (
	closeUsage  = "usage: motty-host close --pane PANE [--json]\n       motty-host close --herdr SESSION (--workspace ID | --tab ID | --pane ID) [--json]"
	killUsage   = "usage: motty-host kill (--tmux-session NAME | --herdr SESSION) [--json]"
	renameUsage = "usage: motty-host rename --name NEW (--tmux-session NAME | --herdr SESSION (--workspace ID | --tab ID | --pane ID)) [--json]"
	newUsage    = "usage: motty-host new (--tmux-session NAME | --herdr SESSION [--workspace ID]) [--name LABEL] [--json]"
)

const maxLabelBytes = 200

// createdReport is what `new --json` prints: the actionReport plus what was created, so the app
// can open it. tmux fills Window and Pane, herdr Workspace, Tab and Pane.
type createdReport struct {
	Version   int    `json:"version"`
	OK        bool   `json:"ok"`
	Error     string `json:"error,omitempty"`
	Workspace string `json:"workspace,omitempty"`
	Tab       string `json:"tab,omitempty"`
	Window    string `json:"window,omitempty"`
	Pane      string `json:"pane,omitempty"`
}

// checkLabel refuses names no one typed on purpose: empty, too long, control characters, and a
// leading "-" that tmux would read as an option.
func checkLabel(label string) error {
	switch {
	case strings.TrimSpace(label) == "":
		return errors.New("the name is empty")
	case len(label) > maxLabelBytes:
		return fmt.Errorf("the name is longer than %d bytes", maxLabelBytes)
	case strings.HasPrefix(label, "-"):
		return errors.New("the name must not start with -")
	case strings.IndexFunc(label, unicode.IsControl) >= 0:
		return errors.New("the name holds control characters")
	}
	return nil
}

// checkTmuxSessionName: tmux turns ":" and "." in session names into "_", so the name would not
// be the one asked for.
func checkTmuxSessionName(name string) error {
	if err := checkLabel(name); err != nil {
		return err
	}
	if strings.ContainsAny(name, ":.") {
		return errors.New("tmux session names cannot hold : or .")
	}
	return nil
}

// tmuxSessionTarget names exactly one session: without "=" tmux also takes a prefix of a name,
// and a phone showing a stale list must never close a different session.
func tmuxSessionTarget(name string) string { return "=" + name }

// exec runs tmux and returns stdout, with tmux's own message as the error.
func (t *tmuxClient) exec(args ...string) (string, error) {
	if t.socket != "" {
		args = append([]string{"-S", t.socket}, args...)
	}
	var stderr bytes.Buffer
	cmd := exec.Command(t.bin, args...)
	cmd.Stderr = &stderr
	out, err := cmd.Output()
	if err != nil {
		if message := strings.TrimSpace(stderr.String()); message != "" {
			return "", errors.New(message)
		}
		return "", fmt.Errorf("tmux %s: %v", args[0], err)
	}
	return strings.TrimRight(string(out), "\n"), nil
}

// herdrTarget is the one herdr workspace, tab or pane a command names.
type herdrTarget struct {
	kind string // "workspace", "tab" or "pane"
	id   string
}

// oneHerdrTarget checks that exactly one of --workspace, --tab and --pane is given and valid.
func oneHerdrTarget(session, workspace, tab, pane string) (herdrTarget, error) {
	if !validHerdrSession(session) {
		return herdrTarget{}, fmt.Errorf("invalid herdr session %q", session)
	}
	var targets []herdrTarget
	for _, t := range []herdrTarget{{"workspace", workspace}, {"tab", tab}, {"pane", pane}} {
		if t.id == "" {
			continue
		}
		if !validHerdrID(t.id) {
			return herdrTarget{}, fmt.Errorf("invalid herdr id %q", t.id)
		}
		targets = append(targets, t)
	}
	if len(targets) != 1 {
		return herdrTarget{}, errors.New("name exactly one of --workspace, --tab and --pane")
	}
	return targets[0], nil
}

// params is the API target of t: {"workspace_id": …}, {"tab_id": …} or {"pane_id": …}.
func (t herdrTarget) params() map[string]any { return map[string]any{t.kind + "_id": t.id} }

// --- close ---

// close closes a tmux pane, or a herdr workspace, tab or pane. herdr closes a tab's workspace
// with its last tab, and a tab with its last pane.
func (a *app) close(args []string) error {
	fs := a.flags("close")
	asJSON := fs.Bool("json", false, "print JSON")
	paneID := fs.String("pane", "", "tmux pane id, like %3, or with --herdr a herdr pane id, like w1:p3")
	session := fs.String("herdr", "", "herdr session name")
	workspace := fs.String("workspace", "", "herdr workspace id, like w1")
	tab := fs.String("tab", "", "herdr tab id, like w1:t2")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() != 0 {
		return errors.New(closeUsage)
	}
	if *session != "" {
		return a.report(*asJSON, a.closeHerdr(*session, *workspace, *tab, *paneID))
	}
	if *paneID == "" || *workspace != "" || *tab != "" {
		return errors.New(closeUsage)
	}
	t, refusal := a.paneTmux(*paneID)
	if refusal == nil {
		_, refusal = t.exec("kill-pane", "-t", *paneID)
	}
	return a.report(*asJSON, refusal)
}

func (a *app) closeHerdr(session, workspace, tab, pane string) error {
	target, err := oneHerdrTarget(session, workspace, tab, pane)
	if err != nil {
		return err
	}
	h := findHerdr(a.env)
	if h == nil {
		return errors.New("herdr not found")
	}
	// Linked worktree workspaces close only as a group (workspace_group_close_required); the
	// app shows herdr's message rather than closing more than the user picked.
	return h.request(session, target.kind+".close", target.params())
}

// --- kill ---

// kill ends a whole tmux session (kill-session) or stops a herdr session (`session stop`, which
// ends its panes; herdr keeps the stopped session in its list to start again).
func (a *app) kill(args []string) error {
	fs := a.flags("kill")
	asJSON := fs.Bool("json", false, "print JSON")
	tmuxSession := fs.String("tmux-session", "", "tmux session name")
	herdrSession := fs.String("herdr", "", "herdr session name")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() != 0 || (*tmuxSession == "") == (*herdrSession == "") {
		return errors.New(killUsage)
	}
	if *herdrSession != "" {
		return a.report(*asJSON, a.stopHerdrSession(*herdrSession))
	}
	t := a.defaultTmux()
	if t == nil {
		return a.report(*asJSON, errors.New("tmux not found"))
	}
	_, refusal := t.exec("kill-session", "-t", tmuxSessionTarget(*tmuxSession))
	return a.report(*asJSON, refusal)
}

func (a *app) stopHerdrSession(session string) error {
	if !validHerdrSession(session) {
		return fmt.Errorf("invalid herdr session %q", session)
	}
	h := findHerdr(a.env)
	if h == nil {
		return errors.New("herdr not found")
	}
	// Refuse what is not running, so a stale list cannot start and stop a session.
	if _, err := h.socketPath(session); err != nil {
		return err
	}
	var stderr bytes.Buffer
	cmd := exec.Command(h.bin, "session", "stop", session, "--json")
	cmd.Stderr = &stderr
	out, err := cmd.Output()
	if err != nil {
		if message := firstNonEmpty(herdrError(out), herdrError(bytes.TrimSpace(stderr.Bytes())), strings.TrimSpace(stderr.String())); message != "" {
			return errors.New(message)
		}
		return fmt.Errorf("herdr session stop: %v", err)
	}
	return nil
}

// --- rename ---

// rename renames a tmux session, or a herdr workspace, tab or pane. herdr sessions have no
// rename.
func (a *app) rename(args []string) error {
	fs := a.flags("rename")
	asJSON := fs.Bool("json", false, "print JSON")
	name := fs.String("name", "", "the new name")
	tmuxSession := fs.String("tmux-session", "", "tmux session name")
	session := fs.String("herdr", "", "herdr session name")
	workspace := fs.String("workspace", "", "herdr workspace id, like w1")
	tab := fs.String("tab", "", "herdr tab id, like w1:t2")
	paneID := fs.String("pane", "", "herdr pane id, like w1:p3")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() != 0 || (*tmuxSession == "") == (*session == "") {
		return errors.New(renameUsage)
	}
	if *session != "" {
		return a.report(*asJSON, a.renameHerdr(*session, *workspace, *tab, *paneID, *name))
	}
	if *workspace != "" || *tab != "" || *paneID != "" {
		return errors.New(renameUsage)
	}
	if err := checkTmuxSessionName(*name); err != nil {
		return a.report(*asJSON, err)
	}
	t := a.defaultTmux()
	if t == nil {
		return a.report(*asJSON, errors.New("tmux not found"))
	}
	_, refusal := t.exec("rename-session", "-t", tmuxSessionTarget(*tmuxSession), *name)
	return a.report(*asJSON, refusal)
}

func (a *app) renameHerdr(session, workspace, tab, pane, name string) error {
	target, err := oneHerdrTarget(session, workspace, tab, pane)
	if err != nil {
		return err
	}
	if err := checkLabel(name); err != nil {
		return err
	}
	h := findHerdr(a.env)
	if h == nil {
		return errors.New("herdr not found")
	}
	params := target.params()
	params["label"] = name
	return h.request(session, target.kind+".rename", params)
}

// --- new ---

// new opens a window in a tmux session (and makes it the session's current one), or a tab in a
// herdr workspace, or a workspace in a herdr session. herdr's focus stays where it is: the app
// focuses what it opens.
func (a *app) newIn(args []string) error {
	fs := a.flags("new")
	asJSON := fs.Bool("json", false, "print JSON")
	name := fs.String("name", "", "a name for the new window, tab or workspace")
	tmuxSession := fs.String("tmux-session", "", "tmux session name")
	session := fs.String("herdr", "", "herdr session name")
	workspace := fs.String("workspace", "", "herdr workspace id, like w1: a new tab there instead of a new workspace")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if fs.NArg() != 0 || (*tmuxSession == "") == (*session == "") || (*tmuxSession != "" && *workspace != "") {
		return errors.New(newUsage)
	}
	var created createdReport
	var refusal error
	if *name != "" {
		refusal = checkLabel(*name)
	}
	if refusal == nil && *session != "" {
		created, refusal = a.newHerdr(*session, *workspace, *name)
	} else if refusal == nil {
		created, refusal = a.newTmuxWindow(*tmuxSession, *name)
	}
	if !*asJSON {
		if refusal != nil {
			return refusal
		}
		fmt.Fprintln(a.stdout, firstNonEmpty(created.Tab, created.Workspace, created.Window), created.Pane)
		return nil
	}
	created.Version, created.OK = jsonVersion, refusal == nil
	if refusal != nil {
		created = createdReport{Version: jsonVersion, Error: refusal.Error()}
	}
	return a.printJSON(created)
}

func (a *app) newTmuxWindow(session, name string) (createdReport, error) {
	t := a.defaultTmux()
	if t == nil {
		return createdReport{}, errors.New("tmux not found")
	}
	args := []string{"new-window", "-t", tmuxSessionTarget(session) + ":", "-P", "-F", "#{session_name}:#{window_index}\t#{pane_id}"}
	if name != "" {
		args = append(args, "-n", name)
	}
	out, err := t.exec(args...)
	if err != nil {
		return createdReport{}, err
	}
	window, pane, _ := strings.Cut(out, "\t")
	return createdReport{Window: window, Pane: pane}, nil
}

func (a *app) newHerdr(session, workspace, name string) (createdReport, error) {
	if !validHerdrSession(session) {
		return createdReport{}, fmt.Errorf("invalid herdr session %q", session)
	}
	if workspace != "" && !validHerdrID(workspace) {
		return createdReport{}, fmt.Errorf("invalid herdr id %q", workspace)
	}
	h := findHerdr(a.env)
	if h == nil {
		return createdReport{}, errors.New("herdr not found")
	}
	params := map[string]any{"focus": false}
	if name != "" {
		params["label"] = name
	}
	method := "workspace.create"
	if workspace != "" {
		method = "tab.create"
		params["workspace_id"] = workspace
	}
	var result struct {
		Workspace struct {
			WorkspaceID string `json:"workspace_id"`
		} `json:"workspace"`
		Tab struct {
			TabID       string `json:"tab_id"`
			WorkspaceID string `json:"workspace_id"`
		} `json:"tab"`
		RootPane struct {
			PaneID string `json:"pane_id"`
		} `json:"root_pane"`
	}
	if err := h.requestResult(session, method, params, &result); err != nil {
		return createdReport{}, err
	}
	return createdReport{
		Workspace: firstNonEmpty(result.Workspace.WorkspaceID, result.Tab.WorkspaceID, workspace),
		Tab:       result.Tab.TabID,
		Pane:      result.RootPane.PaneID,
	}, nil
}
