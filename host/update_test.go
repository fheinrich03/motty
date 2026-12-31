package main

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// fakeReleases serves a GitHub-like releases API and the assets' downloads; releases are newest first.
type fakeReleases struct {
	releases []release
	files    map[string]string // asset download path → content
	requests int
}

func (f *fakeReleases) serve(t *testing.T) *httptest.Server {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		f.requests++
		switch {
		case r.URL.Path == "/releases/latest":
			for _, candidate := range f.releases {
				if !candidate.Prerelease && !candidate.Draft {
					json.NewEncoder(w).Encode(candidate)
					return
				}
			}
			http.NotFound(w, r)
		case strings.HasPrefix(r.URL.Path, "/releases/tags/"):
			tag := strings.TrimPrefix(r.URL.Path, "/releases/tags/")
			for _, candidate := range f.releases {
				if candidate.Tag == tag {
					json.NewEncoder(w).Encode(candidate)
					return
				}
			}
			http.NotFound(w, r)
		case r.URL.Path == "/releases":
			page := r.URL.Query().Get("page")
			if page != "1" {
				w.Write([]byte("[]"))
				return
			}
			json.NewEncoder(w).Encode(f.releases)
		default:
			content, ok := f.files[r.URL.Path]
			if !ok {
				http.NotFound(w, r)
				return
			}
			w.Write([]byte(content))
		}
	}))
	t.Cleanup(server.Close)
	old := releasesAPI
	releasesAPI = server.URL
	t.Cleanup(func() { releasesAPI = old })
	// Asset URLs point at the server, which only exists now.
	for i := range f.releases {
		for j := range f.releases[i].Assets {
			f.releases[i].Assets[j].URL = server.URL + f.releases[i].Assets[j].URL
		}
	}
	return server
}

// fakeRelease has this platform's binary with the given content and a matching SHA256SUMS.
func fakeRelease(f *fakeReleases, tag string, prerelease bool, published string, binary string) release {
	name := platformBinary()
	sum := sha256.Sum256([]byte(binary))
	sums := hex.EncodeToString(sum[:]) + "  " + name + "\n" + strings.Repeat("0", 64) + "  motty-debug.apk\n"
	if f.files == nil {
		f.files = map[string]string{}
	}
	f.files["/download/"+tag+"/"+name] = binary
	f.files["/download/"+tag+"/SHA256SUMS"] = sums
	when, _ := time.Parse(time.RFC3339, published)
	return release{
		Tag:        tag,
		Name:       tag,
		Prerelease: prerelease,
		Published:  when,
		Assets: []releaseAsset{
			{Name: "motty-debug.apk", URL: "/download/" + tag + "/motty-debug.apk"},
			{Name: name, URL: "/download/" + tag + "/" + name, Size: int64(len(binary))},
			{Name: "SHA256SUMS", URL: "/download/" + tag + "/SHA256SUMS"},
		},
	}
}

// installedBinary is a fake motty-host at a temp path that update replaces; version is its tag.
func installedBinary(t *testing.T, installedVersion string) string {
	path := filepath.Join(t.TempDir(), "motty-host")
	if err := os.WriteFile(path, []byte("old binary"), 0o755); err != nil {
		t.Fatal(err)
	}
	oldPath, oldVersion := executablePath, version
	executablePath = func() (string, error) { return path, nil }
	version = installedVersion
	t.Cleanup(func() { executablePath, version = oldPath, oldVersion })
	return path
}

func readFile(t *testing.T, path string) string {
	t.Helper()
	data, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	return string(data)
}

func TestNewestRelease(t *testing.T) {
	binary := platformBinary()
	withAssets := func(tag string, prerelease bool, names ...string) release {
		r := release{Tag: tag, Prerelease: prerelease}
		for _, name := range names {
			r.Assets = append(r.Assets, releaseAsset{Name: name})
		}
		return r
	}
	releases := []release{
		withAssets("snapshot-main-3", true, binary, checksumsAsset),
		withAssets("v0.3.0-draft", false, binary, checksumsAsset),
		withAssets("snapshot-main-2", true, binary), // no checksums: not installable
		withAssets("v0.2.0", false, binary, checksumsAsset),
		withAssets("snapshot-main", true, "motty-snapshot-main.apk"),
	}
	releases[1].Draft = true
	if got := newestRelease(releases, binary, false); got == nil || got.Tag != "snapshot-main-3" {
		t.Errorf("newest = %v, want snapshot-main-3", got)
	}
	if got := newestRelease(releases, binary, true); got == nil || got.Tag != "v0.2.0" {
		t.Errorf("newest stable = %v, want v0.2.0", got)
	}
	if got := newestRelease(releases[4:], binary, false); got != nil {
		t.Errorf("newest without installable releases = %v, want none", got)
	}
	if got := newestRelease(releases, "motty-host-plan9-mips", false); got != nil {
		t.Errorf("newest for another platform = %v, want none", got)
	}
}

func TestIsInstalled(t *testing.T) {
	for _, tc := range []struct {
		installed, tag string
		want           bool
	}{
		{"0.2.0", "v0.2.0", true},
		{"v0.2.0", "v0.2.0", true},
		{"snapshot-main-20261231-110853-de3ed94", "snapshot-main-20261231-110853-de3ed94", true},
		{"0.2.0", "v0.2.1", false},
		{"dev", "v0.2.0", false},
	} {
		if got := isInstalled(tc.installed, tc.tag); got != tc.want {
			t.Errorf("isInstalled(%q, %q) = %v", tc.installed, tc.tag, got)
		}
	}
}

func TestParseChecksums(t *testing.T) {
	sums := parseChecksums(strings.Repeat("ab", 32) + "  motty-host-linux-amd64\n" +
		strings.Repeat("CD", 32) + " *motty-debug.apk\n" +
		"garbage line\n" +
		"1234  short-hash\n")
	if sums["motty-host-linux-amd64"] != strings.Repeat("ab", 32) {
		t.Errorf("text mode entry: %v", sums)
	}
	if sums["motty-debug.apk"] != strings.Repeat("cd", 32) {
		t.Errorf("binary mode entry is not lowercased: %v", sums)
	}
	if len(sums) != 2 {
		t.Errorf("parsed %d entries, want 2: %v", len(sums), sums)
	}
}

func TestUpdateStable(t *testing.T) {
	testHome(t)
	f := &fakeReleases{}
	f.releases = []release{
		fakeRelease(f, "snapshot-main-20270102-000000-bbbbbbb", true, "2027-01-02T00:00:00Z", "snapshot binary"),
		fakeRelease(f, "v0.2.0", false, "2027-01-01T00:00:00Z", "stable binary"),
	}
	f.serve(t)
	path := installedBinary(t, "snapshot-main-20261231-000000-aaaaaaa")

	out, code := runCLI(t, "", "update")
	if code != 0 {
		t.Fatalf("update failed (%d):\n%s", code, out)
	}
	if got := readFile(t, path); got != "stable binary" {
		t.Errorf("binary = %q, want the stable one", got)
	}
	if got := readFile(t, path+".old"); got != "old binary" {
		t.Errorf("old binary = %q", got)
	}
	if info, _ := os.Stat(path); info.Mode().Perm()&0o111 == 0 {
		t.Errorf("new binary is not executable: %v", info.Mode())
	}
	if !strings.Contains(out, "v0.2.0") {
		t.Errorf("output does not name the release:\n%s", out)
	}
	if leftovers, _ := filepath.Glob(filepath.Join(filepath.Dir(path), ".motty-host-update-*")); len(leftovers) != 0 {
		t.Errorf("staged files left behind: %v", leftovers)
	}
}

func TestUpdateWithoutStableRelease(t *testing.T) {
	testHome(t)
	f := &fakeReleases{}
	f.releases = []release{fakeRelease(f, "snapshot-main-20270102-000000-bbbbbbb", true, "2027-01-02T00:00:00Z", "snapshot binary")}
	f.serve(t)
	path := installedBinary(t, "dev")

	out, code := runCLI(t, "", "update")
	if code != 1 || !strings.Contains(out, "no stable release") || !strings.Contains(out, "--unstable") {
		t.Fatalf("update without stable release (%d):\n%s", code, out)
	}
	if got := readFile(t, path); got != "old binary" {
		t.Errorf("binary changed to %q", got)
	}

	out, code = runCLI(t, "", "update", "--unstable")
	if code != 0 {
		t.Fatalf("update --unstable failed (%d):\n%s", code, out)
	}
	if got := readFile(t, path); got != "snapshot binary" {
		t.Errorf("binary = %q, want the snapshot", got)
	}
}

func TestUpdateToTag(t *testing.T) {
	testHome(t)
	f := &fakeReleases{}
	f.releases = []release{
		fakeRelease(f, "snapshot-main-20270102-000000-bbbbbbb", true, "2027-01-02T00:00:00Z", "new snapshot"),
		fakeRelease(f, "snapshot-main-20270101-000000-aaaaaaa", true, "2027-01-01T00:00:00Z", "old snapshot"),
	}
	f.serve(t)
	path := installedBinary(t, "snapshot-main-20270102-000000-bbbbbbb")

	out, code := runCLI(t, "", "update", "snapshot-main-20270101-000000-aaaaaaa")
	if code != 0 || readFile(t, path) != "old snapshot" {
		t.Fatalf("update to an older tag (%d):\n%s", code, out)
	}

	out, code = runCLI(t, "", "update", "snapshot-gone")
	if code != 1 || !strings.Contains(out, `no release is tagged "snapshot-gone"`) {
		t.Errorf("update to a missing tag (%d):\n%s", code, out)
	}
}

func TestUpdateAlreadyInstalled(t *testing.T) {
	testHome(t)
	f := &fakeReleases{}
	f.releases = []release{fakeRelease(f, "v0.2.0", false, "2027-01-01T00:00:00Z", "stable binary")}
	f.serve(t)
	path := installedBinary(t, "0.2.0")

	out, code := runCLI(t, "", "update")
	if code != 0 || !strings.Contains(out, "already installed") {
		t.Fatalf("update of the installed version (%d):\n%s", code, out)
	}
	if got := readFile(t, path); got != "old binary" {
		t.Errorf("binary replaced by %q", got)
	}
	if _, err := os.Stat(path + ".old"); err == nil {
		t.Error("an .old binary was written without an update")
	}
}

func TestUpdateChecksumMismatch(t *testing.T) {
	testHome(t)
	f := &fakeReleases{}
	f.releases = []release{fakeRelease(f, "v0.2.0", false, "2027-01-01T00:00:00Z", "stable binary")}
	f.files["/download/v0.2.0/"+platformBinary()] = "tampered binary"
	f.serve(t)
	path := installedBinary(t, "dev")

	out, code := runCLI(t, "", "update")
	if code != 1 || !strings.Contains(out, "checksum mismatch") {
		t.Fatalf("update with a bad checksum (%d):\n%s", code, out)
	}
	if got := readFile(t, path); got != "old binary" {
		t.Errorf("binary replaced by %q", got)
	}
	leftovers, _ := filepath.Glob(filepath.Join(filepath.Dir(path), "*"))
	if len(leftovers) != 1 {
		t.Errorf("files next to the binary after a failed update: %v", leftovers)
	}
}

func TestUpdateCheck(t *testing.T) {
	testHome(t)
	f := &fakeReleases{}
	f.releases = []release{
		fakeRelease(f, "snapshot-main-20270102-000000-bbbbbbb", true, "2027-01-02T00:00:00Z", "snapshot binary"),
		fakeRelease(f, "v0.2.0", false, "2027-01-01T00:00:00Z", "stable binary"),
	}
	f.serve(t)
	path := installedBinary(t, "0.2.0")

	out, code := runCLI(t, "", "update", "--check")
	if code != 0 {
		t.Fatalf("update --check failed (%d):\n%s", code, out)
	}
	for _, want := range []string{"installed:       0.2.0", "latest stable:   v0.2.0", ", installed", "newest snapshot: snapshot-main-20270102-000000-bbbbbbb", "--unstable"} {
		if !strings.Contains(out, want) {
			t.Errorf("output lacks %q:\n%s", want, out)
		}
	}
	if got := readFile(t, path); got != "old binary" {
		t.Errorf("--check replaced the binary with %q", got)
	}
}

func TestUpdateSelectNeedsTerminal(t *testing.T) {
	testHome(t)
	f := &fakeReleases{}
	f.serve(t)
	installedBinary(t, "dev")
	out, code := runCLI(t, "", "update", "--select")
	if code != 1 || !strings.Contains(out, "needs a terminal") {
		t.Errorf("update --select without a terminal (%d):\n%s", code, out)
	}
	if f.requests != 0 {
		t.Errorf("asked GitHub %d times before failing", f.requests)
	}
}

func TestUpdateRateLimited(t *testing.T) {
	testHome(t)
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-RateLimit-Remaining", "0")
		w.Header().Set("X-RateLimit-Reset", fmt.Sprint(time.Now().Add(time.Hour).Unix()))
		w.WriteHeader(http.StatusForbidden)
	}))
	defer server.Close()
	old := releasesAPI
	releasesAPI = server.URL
	defer func() { releasesAPI = old }()
	installedBinary(t, "dev")

	out, code := runCLI(t, "", "update")
	if code != 1 || !strings.Contains(out, "limit") || !strings.Contains(out, "GITHUB_TOKEN") {
		t.Errorf("rate-limited update (%d):\n%s", code, out)
	}
}

func TestReplaceBinaryThroughSymlink(t *testing.T) {
	dir := t.TempDir()
	realPath := filepath.Join(dir, "real", "motty-host")
	os.MkdirAll(filepath.Dir(realPath), 0o755)
	os.WriteFile(realPath, []byte("old binary"), 0o755)
	link := filepath.Join(dir, "motty-host")
	if err := os.Symlink(realPath, link); err != nil {
		t.Skip("no symlinks here:", err)
	}
	os.WriteFile(realPath+".old", []byte("older binary"), 0o755)

	testHome(t)
	f := &fakeReleases{}
	f.releases = []release{fakeRelease(f, "v0.2.0", false, "2027-01-01T00:00:00Z", "stable binary")}
	f.serve(t)
	oldPath, oldVersion := executablePath, version
	executablePath = func() (string, error) { return link, nil }
	version = "dev"
	defer func() { executablePath, version = oldPath, oldVersion }()

	out, code := runCLI(t, "", "update")
	if code != 0 {
		t.Fatalf("update through a symlink failed (%d):\n%s", code, out)
	}
	if target, err := os.Readlink(link); err != nil || target != realPath {
		t.Errorf("symlink now points at %q (%v)", target, err)
	}
	if got := readFile(t, link); got != "stable binary" {
		t.Errorf("binary behind the symlink = %q", got)
	}
	if got := readFile(t, realPath+".old"); got != "old binary" {
		t.Errorf("previous .old was not replaced: %q", got)
	}
}
