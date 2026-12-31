package main

import (
	"bufio"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/ktr0731/go-fuzzyfinder"
	"golang.org/x/term"
)

// releasesAPI is the GitHub REST API of the repository that publishes motty-host; tests point it
// at a local server.
var releasesAPI = "https://api.github.com/repos/fheinrich03/motty"

// executablePath is the binary that update replaces; tests point it at a temp file.
var executablePath = os.Executable

// checksumsAsset lists the SHA-256 of every asset of a release, in sha256sum's format.
const checksumsAsset = "SHA256SUMS"

// releasesPerPage is GitHub's maximum, so a search through old snapshots needs few requests.
const releasesPerPage = 100

// errNoStable is the normal answer of the stable channel before the first v* tag.
var errNoStable = errors.New("there is no stable release yet; motty-host update --unstable installs the newest snapshot, " +
	"motty-host update --select picks one")

// release is the part of a GitHub release that update reads. Snapshots are pre-releases.
type release struct {
	Tag        string         `json:"tag_name"`
	Name       string         `json:"name"`
	Prerelease bool           `json:"prerelease"`
	Draft      bool           `json:"draft"`
	Published  time.Time      `json:"published_at"`
	Assets     []releaseAsset `json:"assets"`
}

type releaseAsset struct {
	Name string `json:"name"`
	URL  string `json:"browser_download_url"`
	Size int64  `json:"size"`
}

func (r release) channel() string {
	if r.Prerelease {
		return "snapshot"
	}
	return "stable"
}

func (r release) asset(name string) (releaseAsset, bool) {
	for _, candidate := range r.Assets {
		if candidate.Name == name {
			return candidate, true
		}
	}
	return releaseAsset{}, false
}

// installable reports whether the release has a verifiable motty-host for this platform. Old
// snapshots from before the checksums file are not.
func (r release) installable(binary string) bool {
	_, hasBinary := r.asset(binary)
	_, hasChecksums := r.asset(checksumsAsset)
	return !r.Draft && hasBinary && hasChecksums
}

// platformBinary is the asset name CI builds for this OS and architecture.
func platformBinary() string { return fmt.Sprintf("motty-host-%s-%s", runtime.GOOS, runtime.GOARCH) }

// newestRelease is the first installable release in GitHub's order (newest first); with
// stableOnly it skips snapshots. Nil if there is none.
func newestRelease(releases []release, binary string, stableOnly bool) *release {
	for i := range releases {
		if stableOnly && releases[i].Prerelease {
			continue
		}
		if releases[i].installable(binary) {
			return &releases[i]
		}
	}
	return nil
}

// isInstalled matches the version embedded at build time against a release tag. Stable builds
// may carry the tag with or without its "v".
func isInstalled(installed, tag string) bool {
	return installed == tag || "v"+installed == tag
}

// releaseClient reads releases from the GitHub API. A token in GITHUB_TOKEN or GH_TOKEN raises
// the limit of 60 unauthenticated requests an hour.
type releaseClient struct {
	base  string
	token string
	http  *http.Client
}

func (a *app) releaseClient() *releaseClient {
	token := a.env.getenv("GITHUB_TOKEN")
	if token == "" {
		token = a.env.getenv("GH_TOKEN")
	}
	return &releaseClient{base: releasesAPI, token: token, http: &http.Client{Timeout: 5 * time.Minute}}
}

var errNotFound = errors.New("not found")

func (c *releaseClient) getJSON(ctx context.Context, path string, into any) error {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, c.base+path, nil)
	if err != nil {
		return err
	}
	req.Header.Set("Accept", "application/vnd.github+json")
	req.Header.Set("X-GitHub-Api-Version", "2022-11-28")
	req.Header.Set("User-Agent", "motty-host/"+version)
	if c.token != "" {
		req.Header.Set("Authorization", "Bearer "+c.token)
	}
	resp, err := c.http.Do(req)
	if err != nil {
		return fmt.Errorf("cannot reach GitHub: %w", err)
	}
	defer resp.Body.Close()
	switch {
	case resp.StatusCode == http.StatusNotFound:
		return errNotFound
	case isRateLimited(resp):
		return rateLimitError(resp)
	case resp.StatusCode != http.StatusOK:
		return fmt.Errorf("GitHub answered %s for %s", resp.Status, path)
	}
	return json.NewDecoder(resp.Body).Decode(into)
}

func isRateLimited(resp *http.Response) bool {
	limited := resp.StatusCode == http.StatusForbidden || resp.StatusCode == http.StatusTooManyRequests
	return limited && resp.Header.Get("X-RateLimit-Remaining") == "0"
}

func rateLimitError(resp *http.Response) error {
	message := "GitHub's request limit for this network is used up"
	if reset, err := strconv.ParseInt(resp.Header.Get("X-RateLimit-Reset"), 10, 64); err == nil {
		message += " until " + time.Unix(reset, 0).Format("15:04")
	}
	return errors.New(message + "; set GITHUB_TOKEN (or GH_TOKEN) to raise it")
}

// latestStable is GitHub's latest release, which never is a pre-release. Nil before the first.
func (c *releaseClient) latestStable(ctx context.Context) (*release, error) {
	var latest release
	err := c.getJSON(ctx, "/releases/latest", &latest)
	if errors.Is(err, errNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &latest, nil
}

// page is one page of all releases, newest first; empty after the last.
func (c *releaseClient) page(ctx context.Context, number int) ([]release, error) {
	var releases []release
	err := c.getJSON(ctx, fmt.Sprintf("/releases?per_page=%d&page=%d", releasesPerPage, number), &releases)
	return releases, err
}

func (c *releaseClient) byTag(ctx context.Context, tag string) (*release, error) {
	var found release
	err := c.getJSON(ctx, "/releases/tags/"+url.PathEscape(tag), &found)
	if errors.Is(err, errNotFound) {
		return nil, fmt.Errorf("no release is tagged %q; motty-host update --select lists them", tag)
	}
	if err != nil {
		return nil, err
	}
	return &found, nil
}

// download writes the asset to w and returns its SHA-256.
func (c *releaseClient) download(ctx context.Context, asset releaseAsset, w io.Writer) (string, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, asset.URL, nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("User-Agent", "motty-host/"+version)
	resp, err := c.http.Do(req)
	if err != nil {
		return "", fmt.Errorf("download %s: %w", asset.Name, err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("download %s: %s", asset.Name, resp.Status)
	}
	hash := sha256.New()
	if _, err := io.Copy(io.MultiWriter(w, hash), resp.Body); err != nil {
		return "", fmt.Errorf("download %s: %w", asset.Name, err)
	}
	return hex.EncodeToString(hash.Sum(nil)), nil
}

// parseChecksums reads sha256sum output: "<hex>  <name>" per line, "*" marking binary mode.
func parseChecksums(data string) map[string]string {
	sums := map[string]string{}
	scanner := bufio.NewScanner(strings.NewReader(data))
	for scanner.Scan() {
		fields := strings.Fields(scanner.Text())
		if len(fields) != 2 || len(fields[0]) != sha256.Size*2 {
			continue
		}
		sums[strings.TrimPrefix(fields[1], "*")] = strings.ToLower(fields[0])
	}
	return sums
}

// --- update ---

func (a *app) update(args []string) error {
	flags := a.flags("update")
	unstable := flags.Bool("unstable", false, "install the newest build, snapshots included")
	selectOne := flags.Bool("select", false, "pick a stable release or snapshot in a fuzzy finder")
	check := flags.Bool("check", false, "only show the installed and the newest versions")
	if err := flags.Parse(args); err != nil {
		return err
	}
	if flags.NArg() > 1 || (flags.NArg() == 1 && (*unstable || *selectOne)) || (*unstable && *selectOne) {
		return errors.New("usage: motty-host update [--check] [--unstable | --select | TAG]")
	}
	ctx := context.Background()
	client := a.releaseClient()
	binary := platformBinary()
	if *check {
		return a.updateCheck(ctx, client, binary)
	}

	var target *release
	var err error
	switch {
	case flags.NArg() == 1:
		target, err = client.byTag(ctx, flags.Arg(0))
	case *selectOne:
		target, err = a.pickRelease(ctx, client, binary)
	case *unstable:
		var releases []release
		releases, err = client.page(ctx, 1)
		target = newestRelease(releases, binary, false)
		if err == nil && target == nil {
			err = errors.New("no release has a motty-host for " + runtime.GOOS + "/" + runtime.GOARCH)
		}
	default:
		target, err = client.latestStable(ctx)
		if err == nil && target == nil {
			err = errNoStable
		}
	}
	if err != nil {
		return err
	}
	if isInstalled(version, target.Tag) {
		fmt.Fprintf(a.stdout, "motty-host %s is already installed\n", version)
		return nil
	}
	return a.installRelease(ctx, client, *target, binary)
}

func (a *app) updateCheck(ctx context.Context, client *releaseClient, binary string) error {
	stable, err := client.latestStable(ctx)
	if err != nil {
		return err
	}
	releases, err := client.page(ctx, 1)
	if err != nil {
		return err
	}
	fmt.Fprintf(a.stdout, "installed:       %s\n", describeInstalled())
	newest := newestRelease(releases, binary, false)
	switch {
	case stable == nil:
		fmt.Fprintln(a.stdout, "latest stable:   none yet")
	default:
		fmt.Fprintf(a.stdout, "latest stable:   %s (%s)%s\n", stable.Tag, stable.Published.Local().Format("2006-01-02 15:04"), installedMark(stable.Tag))
	}
	if newest != nil && newest.Prerelease {
		fmt.Fprintf(a.stdout, "newest snapshot: %s (%s)%s\n", newest.Tag, newest.Published.Local().Format("2006-01-02 15:04"), installedMark(newest.Tag))
	}
	switch {
	case stable != nil && !isInstalled(version, stable.Tag):
		fmt.Fprintln(a.stdout, "motty-host update installs the latest stable release.")
	case newest != nil && !isInstalled(version, newest.Tag):
		fmt.Fprintln(a.stdout, "motty-host update --unstable installs the newest snapshot.")
	default:
		fmt.Fprintln(a.stdout, "Up to date.")
	}
	return nil
}

func describeInstalled() string {
	if version == "dev" {
		return "dev (built from source, not from a release)"
	}
	return version
}

func installedMark(tag string) string {
	if isInstalled(version, tag) {
		return ", installed"
	}
	return ""
}

// installRelease downloads the release's binary for this platform next to the running one, checks it
// against the release's SHA256SUMS and swaps it in.
func (a *app) installRelease(ctx context.Context, client *releaseClient, target release, binary string) error {
	asset, ok := target.asset(binary)
	if !ok {
		return fmt.Errorf("%s has no %s", target.Tag, binary)
	}
	sumsAsset, ok := target.asset(checksumsAsset)
	if !ok {
		return fmt.Errorf("%s has no %s, so its binary cannot be verified", target.Tag, checksumsAsset)
	}
	var sumsText strings.Builder
	if _, err := client.download(ctx, sumsAsset, &sumsText); err != nil {
		return err
	}
	want, ok := parseChecksums(sumsText.String())[binary]
	if !ok {
		return fmt.Errorf("%s of %s lists no %s", checksumsAsset, target.Tag, binary)
	}

	path, err := executablePath()
	if err != nil {
		return err
	}
	// Replace the file itself, so a symlink to it (and every installed hook) keeps working.
	if path, err = filepath.EvalSymlinks(path); err != nil {
		return err
	}
	staged, err := os.CreateTemp(filepath.Dir(path), ".motty-host-update-*")
	if err != nil {
		return fmt.Errorf("cannot write next to %s (%w); run the update as the user who owns it", path, err)
	}
	defer os.Remove(staged.Name())
	fmt.Fprintf(a.stdout, "Downloading %s %s (%.1f MB)…\n", target.Tag, binary, float64(asset.Size)/1e6)
	got, err := client.download(ctx, asset, staged)
	if closeErr := staged.Close(); err == nil {
		err = closeErr
	}
	if err != nil {
		return err
	}
	if got != want {
		return fmt.Errorf("checksum mismatch for %s of %s: got %s, %s says %s; nothing was changed", binary, target.Tag, got, checksumsAsset, want)
	}
	if err := replaceBinary(path, staged.Name()); err != nil {
		return err
	}
	fmt.Fprintf(a.stdout, "motty-host %s → %s (%s) at %s; the previous binary is %s.old\n", version, target.Tag, target.channel(), path, path)
	return nil
}

// replaceBinary keeps the binary at path as path.old and renames staged over it. The rename is
// atomic, so a hook that starts meanwhile runs either the old or the new binary, never nothing.
func replaceBinary(path, staged string) error {
	info, err := os.Stat(path)
	if err != nil {
		return err
	}
	if err := os.Chmod(staged, info.Mode().Perm()|0o111); err != nil {
		return err
	}
	old := path + ".old"
	if err := os.Remove(old); err != nil && !errors.Is(err, fs.ErrNotExist) {
		return fmt.Errorf("remove %s: %w", old, err)
	}
	if err := os.Link(path, old); err != nil {
		if err := copyFile(path, old, info.Mode().Perm()); err != nil {
			return fmt.Errorf("keep the old binary as %s: %w", old, err)
		}
	}
	if err := os.Rename(staged, path); err != nil {
		return fmt.Errorf("replace %s: %w", path, err)
	}
	return nil
}

func copyFile(from, to string, mode fs.FileMode) error {
	source, err := os.Open(from)
	if err != nil {
		return err
	}
	defer source.Close()
	target, err := os.OpenFile(to, os.O_WRONLY|os.O_CREATE|os.O_EXCL, mode)
	if err != nil {
		return err
	}
	if _, err := io.Copy(target, source); err != nil {
		target.Close()
		return err
	}
	return target.Close()
}

// --- the --select picker ---

// pickRelease shows the installable releases in a fuzzy finder. The first page is there at once;
// older pages load in the background and appear while the finder is open.
func (a *app) pickRelease(ctx context.Context, client *releaseClient, binary string) (*release, error) {
	in, isFile := a.stdin.(*os.File)
	if !isFile || !term.IsTerminal(int(in.Fd())) {
		return nil, errors.New("--select needs a terminal; name the release instead: motty-host update TAG")
	}
	first, err := client.page(ctx, 1)
	if err != nil {
		return nil, err
	}
	var lock sync.RWMutex
	choices := installableReleases(first, binary)
	ctx, stop := context.WithCancel(ctx)
	defer stop()
	go func() {
		for number := 2; len(first) == releasesPerPage; number++ {
			next, err := client.page(ctx, number)
			if err != nil || len(next) == 0 {
				return
			}
			lock.Lock()
			choices = append(choices, installableReleases(next, binary)...)
			lock.Unlock()
			first = next
		}
	}()
	index, err := fuzzyfinder.Find(
		&choices,
		func(i int) string { return pickerLine(choices[i]) },
		fuzzyfinder.WithHotReloadLock(lock.RLocker()),
		fuzzyfinder.WithContext(ctx),
		fuzzyfinder.WithHeader("motty-host "+version+" installed · Enter installs · Esc cancels"),
		fuzzyfinder.WithPromptString("release> "),
		fuzzyfinder.WithCursorPosition(fuzzyfinder.CursorPositionTop),
	)
	if errors.Is(err, fuzzyfinder.ErrAbort) {
		return nil, errors.New("nothing selected")
	}
	if err != nil {
		return nil, err
	}
	lock.RLock()
	defer lock.RUnlock()
	picked := choices[index]
	return &picked, nil
}

func installableReleases(releases []release, binary string) []release {
	var kept []release
	for _, candidate := range releases {
		if candidate.installable(binary) {
			kept = append(kept, candidate)
		}
	}
	return kept
}

// pickerLine is what the fuzzy finder matches: channel, date, tag (with the short sha) and title.
func pickerLine(r release) string {
	line := fmt.Sprintf("%-8s  %s  %s", r.channel(), r.Published.Local().Format("2006-01-02 15:04"), r.Tag)
	if isInstalled(version, r.Tag) {
		line += "  (installed)"
	}
	return line
}
