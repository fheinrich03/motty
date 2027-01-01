package main

import (
	"bytes"
	"encoding/json"
	"os"
	"os/exec"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
	"time"
)

func TestSafeUploadName(t *testing.T) {
	cases := map[string]string{
		"photo.jpg":               "photo.jpg",
		"IMG 2027-01-01 (1).HEIC": "IMG_2027-01-01__1_.HEIC",
		"../../etc/passwd":        "passwd",
		"C:\\Users\\me\\a b.png":  "a_b.png",
		".hidden":                 "hidden",
		"..":                      "file",
		"":                        "file",
		"$(rm -rf ~).txt":         "__rm_-rf___.txt",
		"Bericht für Felix.pdf":   "Bericht_f_r_Felix.pdf",
		"---":                     "---",
		"日本語":                     "file",
		"a'b\"c;d&e|f`g.txt":      "a_b_c_d_e_f_g.txt",
		"new\nline.txt":           "new_line.txt",
	}
	for input, want := range cases {
		if got := safeUploadName(input); got != want {
			t.Errorf("safeUploadName(%q) = %q, want %q", input, got, want)
		}
	}
	long := strings.Repeat("x", 300) + ".jpeg"
	got := safeUploadName(long)
	if len(got) != maxUploadNameBytes || !strings.HasSuffix(got, ".jpeg") {
		t.Errorf("long name: %d bytes, %q", len(got), got)
	}
}

func TestStoreUpload(t *testing.T) {
	root := filepath.Join(t.TempDir(), "uploads")
	now := time.Date(2027, 1, 1, 16, 0, 0, 0, time.UTC)
	payload := bytes.Repeat([]byte("photo"), 1000)

	first, err := storeUpload(root, "My Photo.JPG", bytes.NewReader(payload), 1<<20, now)
	if err != nil {
		t.Fatal(err)
	}
	second, err := storeUpload(root, "My Photo.JPG", bytes.NewReader(payload), 1<<20, now)
	if err != nil {
		t.Fatal(err)
	}
	if first.Path == second.Path {
		t.Fatalf("two uploads share %s", first.Path)
	}
	if !strings.HasPrefix(first.Path, filepath.Join(root, "2027-01-01")+string(filepath.Separator)) || filepath.Base(first.Path) != "My_Photo.JPG" {
		t.Errorf("path %s", first.Path)
	}
	if first.Size != int64(len(payload)) {
		t.Errorf("size %d", first.Size)
	}
	got, err := os.ReadFile(first.Path)
	if err != nil || !bytes.Equal(got, payload) {
		t.Fatalf("content differs: %v", err)
	}
	info, _ := os.Stat(first.Path)
	dirInfo, _ := os.Stat(filepath.Dir(first.Path))
	if info.Mode().Perm() != 0o600 || dirInfo.Mode().Perm() != 0o700 {
		t.Errorf("modes %v %v", info.Mode().Perm(), dirInfo.Mode().Perm())
	}
	entries, _ := os.ReadDir(filepath.Dir(first.Path))
	if len(entries) != 1 {
		t.Errorf("leftovers next to the file: %v", entries)
	}

	// Exactly the limit fits, one byte more is refused and leaves nothing.
	if _, err := storeUpload(root, "edge.bin", bytes.NewReader(make([]byte, 100)), 100, now); err != nil {
		t.Errorf("file at the limit: %v", err)
	}
	before := countFiles(t, root)
	if _, err := storeUpload(root, "big.bin", bytes.NewReader(make([]byte, 101)), 100, now); err == nil || !strings.Contains(err.Error(), "file too large: the limit is 100 bytes") {
		t.Errorf("too large: %v", err)
	}
	if _, err := storeUpload(root, "empty.bin", bytes.NewReader(nil), 100, now); err == nil || !strings.Contains(err.Error(), "empty") {
		t.Errorf("empty: %v", err)
	}
	if after := countFiles(t, root); after != before {
		t.Errorf("a refused upload left files behind: %d -> %d", before, after)
	}
}

func countFiles(t *testing.T, root string) int {
	t.Helper()
	count := 0
	filepath.WalkDir(root, func(_ string, entry os.DirEntry, _ error) error {
		if entry != nil && !entry.IsDir() {
			count++
		}
		return nil
	})
	return count
}

func TestCleanupUploads(t *testing.T) {
	root := filepath.Join(t.TempDir(), "uploads")
	// Ages are relative to the real clock: only folders carry their age (Chtimes), links do not.
	now := time.Now()

	makeUpload := func(date, id string, age time.Duration) string {
		dir := filepath.Join(root, date, id)
		os.MkdirAll(dir, 0o700)
		os.WriteFile(filepath.Join(dir, "a.png"), []byte("x"), 0o600)
		when := now.Add(-age)
		os.Chtimes(dir, when, when)
		return dir
	}
	old := makeUpload("2027-01-01", "aaaaaaaa", 9*24*time.Hour)
	oldTwin := makeUpload("2027-01-01", "bbbbbbbb", 8*24*time.Hour)
	recent := makeUpload("2027-01-05", "cccccccc", 5*24*time.Hour)
	mixedOld := makeUpload("2027-01-03", "dddddddd", 7*24*time.Hour+time.Minute)
	mixedNew := makeUpload("2027-01-03", "eeeeeeee", time.Hour)
	// A stray file at the top is not touched.
	os.WriteFile(filepath.Join(root, "notes.txt"), []byte("x"), 0o600)

	cleanupUploads(root, now)

	exists := func(path string) bool { _, err := os.Lstat(path); return err == nil }
	if exists(old) || exists(oldTwin) || exists(mixedOld) {
		t.Errorf("old uploads are still there")
	}
	if !exists(recent) || !exists(mixedNew) {
		t.Errorf("recent uploads were removed")
	}
	if exists(filepath.Join(root, "2027-01-01")) {
		t.Errorf("the empty date folder stayed")
	}
	if !exists(filepath.Join(root, "2027-01-03")) || !exists(filepath.Join(root, "2027-01-05")) {
		t.Errorf("a date folder with recent uploads was removed")
	}
	if !exists(filepath.Join(root, "notes.txt")) {
		t.Errorf("a stray file was removed")
	}
	// A missing folder is fine.
	cleanupUploads(filepath.Join(t.TempDir(), "nothing"), now)
}

func TestCleanupDoesNotFollowSymlinks(t *testing.T) {
	root := filepath.Join(t.TempDir(), "uploads")
	outside := filepath.Join(t.TempDir(), "keep-me")
	os.MkdirAll(outside, 0o700)
	os.WriteFile(filepath.Join(outside, "precious.txt"), []byte("x"), 0o600)
	link := filepath.Join(root, "2027-01-02", "ffffffff")
	os.MkdirAll(filepath.Dir(link), 0o700)
	if err := os.Symlink(outside, link); err != nil {
		t.Fatal(err)
	}
	// A clock a month ahead makes the link (just created) old: it goes as a link, its target stays.
	cleanupUploads(root, time.Now().Add(30*24*time.Hour))
	if _, err := os.Lstat(link); err == nil {
		t.Errorf("the old symlink stayed")
	}
	if _, err := os.Stat(filepath.Join(outside, "precious.txt")); err != nil {
		t.Errorf("cleanup followed a symlink out of the uploads folder")
	}
}

func TestUploadCommand(t *testing.T) {
	home := testHome(t)
	uploads := filepath.Join(home, ".cache", "motty", "uploads")

	// An upload from months ago goes when a new one arrives.
	stale := filepath.Join(uploads, "2026-06-01", "deadbeef")
	os.MkdirAll(stale, 0o700)
	os.WriteFile(filepath.Join(stale, "old.png"), []byte("x"), 0o600)
	long := time.Now().Add(-30 * 24 * time.Hour)
	os.Chtimes(stale, long, long)

	payload := "\x89PNG fake image bytes"
	out, code := runCLI(t, payload, "upload", "--name", "Screenshot 1.png")
	if code != 0 {
		t.Fatalf("upload: %d %s", code, out)
	}
	var reply struct {
		Version int    `json:"version"`
		Path    string `json:"path"`
		Size    int64  `json:"size"`
	}
	if err := json.Unmarshal([]byte(out), &reply); err != nil {
		t.Fatal(err, out)
	}
	if reply.Version != jsonVersion || reply.Size != int64(len(payload)) || filepath.Base(reply.Path) != "Screenshot_1.png" ||
		!strings.HasPrefix(reply.Path, uploads+string(filepath.Separator)) {
		t.Errorf("reply %+v", reply)
	}
	if got, _ := os.ReadFile(reply.Path); string(got) != payload {
		t.Errorf("stored %q", got)
	}
	if _, err := os.Stat(stale); err == nil {
		t.Errorf("the 30-day-old upload stayed")
	}

	if out, code := runCLI(t, strings.Repeat("x", 11), "upload", "--name", "big.bin", "--max-bytes", "10"); code == 0 || !strings.Contains(out, "file too large: the limit is 10 bytes") {
		t.Errorf("over the limit: %d %s", code, out)
	}
	if out, code := runCLI(t, "x", "upload"); code == 0 || !strings.Contains(out, "usage") {
		t.Errorf("no name: %d %s", code, out)
	}
	if out, code := runCLI(t, "x", "upload", "--name", "a", "--max-bytes", "0"); code == 0 {
		t.Errorf("limit 0 accepted: %s", out)
	}
}

// uploadFile stores content with `motty-host upload` and returns its path on the host.
func uploadFile(t *testing.T, name, content string) string {
	t.Helper()
	out, code := runCLI(t, content, "upload", "--name", name)
	if code != 0 {
		t.Fatalf("upload %s: %s", name, out)
	}
	var reply struct{ Path string }
	if err := json.Unmarshal([]byte(out), &reply); err != nil {
		t.Fatal(err, out)
	}
	return reply.Path
}

func TestSendAttachInTmux(t *testing.T) {
	tmux, err := exec.LookPath("tmux")
	if err != nil {
		t.Skip("tmux not installed")
	}
	testHome(t)
	noTmuxServer(t)
	out := filepath.Join(t.TempDir(), "typed.txt")
	if b, err := exec.Command(tmux, "new-session", "-d", "-s", "chat", "-x", "80", "-y", "24", "cat > "+out).CombinedOutput(); err != nil {
		t.Fatalf("tmux: %v %s", err, b)
	}
	defer exec.Command(tmux, "kill-server").Run()
	pane, err := exec.Command(tmux, "display-message", "-p", "-t", "chat", "#{pane_id}").Output()
	if err != nil {
		t.Fatal(err)
	}
	id := strings.TrimSpace(string(pane))

	image := uploadFile(t, "red.PNG", "png")
	file := uploadFile(t, "notes.txt", "hello")
	if o, code := runCLI(t, "what is this?\n", "send", "--pane", id, "--attach", image, "--attach", file); code != 0 {
		t.Fatalf("send with attachments: %s", o)
	}
	// Attachments only, no text.
	if o, code := runCLI(t, "", "send", "--pane", id, "--attach", image); code != 0 {
		t.Fatalf("send attachments only: %s", o)
	}
	want := image + file + " what is this?\n" + image + "\n"
	deadline := time.Now().Add(5 * time.Second)
	var got []byte
	for time.Now().Before(deadline) {
		got, _ = os.ReadFile(out)
		if string(got) == want {
			break
		}
		time.Sleep(100 * time.Millisecond)
	}
	if string(got) != want {
		t.Fatalf("typed %q, want %q", got, want)
	}
}

func TestSendAttachInHerdr(t *testing.T) {
	testHome(t)
	noTmuxServer(t)
	fakeHerdr(t)
	requests := fakeHerdrSocket(t)

	image := uploadFile(t, "shot.jpg", "jpg")
	file := uploadFile(t, "report.pdf", "pdf")
	if out, code := runCLI(t, "summarize both\n", "send", "--herdr", "work", "--pane", "w1:p2", "--attach", image, "--attach", file); code != 0 {
		t.Fatalf("send: %s", out)
	}
	type request struct {
		Method string
		Params map[string]any
	}
	var got []request
	for _, r := range requests() {
		params, _ := r["params"].(map[string]any)
		got = append(got, request{Method: r["method"].(string), Params: params})
	}
	// The paths go in as pastes (send_input), even on one line; only plain text is typed.
	want := []request{
		{"pane.send_input", map[string]any{"pane_id": "w1:p2", "text": image}},
		{"pane.send_input", map[string]any{"pane_id": "w1:p2", "text": file + " "}},
		{"pane.send_text", map[string]any{"pane_id": "w1:p2", "text": "summarize both"}},
		{"pane.send_keys", map[string]any{"pane_id": "w1:p2", "keys": []any{"enter"}}},
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("requests:\n%+v\nwant\n%+v", got, want)
	}
}

func TestSendAttachRefusesOtherFiles(t *testing.T) {
	home := testHome(t)
	noTmuxServer(t)
	fakeHerdr(t)
	requests := fakeHerdrSocket(t)

	secret := filepath.Join(home, ".ssh", "id_ed25519")
	os.MkdirAll(filepath.Dir(secret), 0o700)
	os.WriteFile(secret, []byte("key"), 0o600)
	upload := uploadFile(t, "a.png", "x")
	gone := filepath.Join(filepath.Dir(upload), "gone.png")
	for name, path := range map[string]string{
		"outside the uploads":     secret,
		"relative":                "a.png",
		"dot-dot out of uploads":  filepath.Join(filepath.Dir(upload), "..", "..", "..", "..", ".ssh", "id_ed25519"),
		"an upload that is gone":  gone,
		"the uploads folder":      filepath.Dir(upload),
		"with a newline":          upload + "\n",
		"a file next to the tree": filepath.Join(home, ".cache", "motty", "uploads-x", "a.png"),
		"empty":                   "",
	} {
		if out, code := runCLI(t, "look", "send", "--herdr", "work", "--pane", "w1:p2", "--attach", path); code == 0 {
			t.Errorf("%s accepted: %s", name, out)
		}
	}
	if n := len(requests()); n != 0 {
		t.Errorf("%d requests reached herdr", n)
	}
}
