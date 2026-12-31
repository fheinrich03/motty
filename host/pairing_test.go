package main

import (
	"bytes"
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"io"
	"net"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
	"time"
)

const foreignKeys = "# keys I added by hand\n" +
	"ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl laptop\n" +
	"\n" +
	// Looks like motty's comment, but motty-host never wrote it: no forced command.
	"ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIBc0d6M6Vtw0nzaBp1cQTyy1WRdqCfK4vD1+8pN9GWb3 motty-host-pair:abc:1\n" +
	`command="/usr/bin/backup" ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQC7 backup` // no trailing newline

func phoneKeyLine(t *testing.T) (string, []byte) {
	t.Helper()
	public, _, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	blob := ed25519Blob(public)
	return "ssh-ed25519 " + base64.StdEncoding.EncodeToString(blob) + " pixel@motty", blob
}

func testEntry(t *testing.T, id string, expires time.Time) string {
	t.Helper()
	public, _, _ := ed25519.GenerateKey(rand.Reader)
	return pairEntry(id, expires, "/home/me/.local/bin/motty-host", public)
}

func TestPairEntryRoundTrip(t *testing.T) {
	expires := time.Date(2026, 12, 31, 18, 30, 15, 0, time.UTC)
	line := testEntry(t, "abc123", expires)
	want := `restrict,expiry-time="` + expires.Local().Format("20060102150405") + `",command="/home/me/.local/bin/motty-host pair-accept abc123" ssh-ed25519 `
	if !strings.HasPrefix(line, want) || !strings.HasSuffix(line, " motty-host-pair:abc123:"+strconv.FormatInt(expires.Unix(), 10)) {
		t.Fatalf("entry:\n%s", line)
	}
	id, at, ok := parsePairEntry(line + "\n")
	if !ok || id != "abc123" || !at.Equal(expires) {
		t.Fatalf("parsePairEntry = %q %v %v", id, at, ok)
	}
	// The id in the command and in the comment must agree.
	if _, _, ok := parsePairEntry(strings.Replace(line, "pair-accept abc123", "pair-accept other", 1)); ok {
		t.Error("accepted an entry whose ids differ")
	}
}

func TestRemovePairEntriesLeavesForeignLinesAlone(t *testing.T) {
	now := time.Now()
	expired := testEntry(t, "old", now.Add(-time.Minute))
	live := testEntry(t, "new", now.Add(time.Minute))
	split := strings.Index(foreignKeys, "\n\n") + 2 // after the blank line
	data := []byte(expired + "\n" + foreignKeys[:split] + live + "\n" + foreignKeys[split:])

	out, removed := removePairEntries(data, func(_ string, at time.Time) bool { return !at.After(now) })
	if removed != 1 {
		t.Fatalf("removed %d entries", removed)
	}
	want := strings.Replace(string(data), expired+"\n", "", 1)
	if string(out) != want {
		t.Fatalf("got:\n%s\nwant:\n%s", out, want)
	}

	out, removed = removePairEntries(out, func(id string, _ time.Time) bool { return id == "new" })
	if removed != 1 || string(out) != foreignKeys {
		t.Fatalf("removed %d, got:\n%s", removed, out)
	}
	if _, removed = removePairEntries([]byte(foreignKeys), func(string, time.Time) bool { return true }); removed != 0 {
		t.Fatalf("removed %d foreign lines", removed)
	}
}

func TestParsePhoneKeyRejectsAnythingButOneEd25519Key(t *testing.T) {
	line, blob := phoneKeyLine(t)
	got, err := parsePhoneKey(line)
	if err != nil || !bytes.Equal(got, blob) {
		t.Fatalf("parsePhoneKey(valid) = %v, %v", got, err)
	}
	rsa := "AAAAB3NzaC1yc2EAAAADAQABAAABAQC7"
	short := base64.StdEncoding.EncodeToString(blob[:len(blob)-1])
	for _, bad := range []string{
		"",
		line + "\nssh-ed25519 " + base64.StdEncoding.EncodeToString(blob) + " second",
		`command="sh" ` + line,
		"ssh-rsa " + rsa,
		"ssh-ed25519 " + rsa,
		"ssh-ed25519 " + short,
		"ssh-ed25519 not-base64!",
		"ssh-ed25519 " + base64.StdEncoding.EncodeToString(append(append([]byte{}, blob...), 0, 0, 0, 1, 'x')),
	} {
		if _, err := parsePhoneKey(bad); err == nil {
			t.Errorf("accepted %q", bad)
		}
	}
	entry := phoneEntry(blob, "evil\" \ncommand=\"rm -rf ~\" phone")
	if strings.ContainsAny(entry, "\"\n") || !strings.HasPrefix(entry, "ssh-ed25519 "+base64.StdEncoding.EncodeToString(blob)+" ") {
		t.Fatalf("phone entry not sanitized: %q", entry)
	}
	if fields := strings.Fields(entry); len(fields) != 3 {
		t.Fatalf("phone entry has %d fields: %q", len(fields), entry)
	}
}

func TestChooseAddress(t *testing.T) {
	addr := func(name, ip string) interfaceAddress { return interfaceAddress{name, net.ParseIP(ip)} }
	cases := []struct {
		addresses []interfaceAddress
		want      string
	}{
		{[]interfaceAddress{addr("en0", "192.168.1.20"), addr("utun4", "100.101.102.103")}, "100.101.102.103"},
		{[]interfaceAddress{addr("docker0", "172.17.0.1"), addr("eth0", "10.0.0.5")}, "10.0.0.5"},
		{[]interfaceAddress{addr("eth0", "10.0.0.5"), addr("wlan0", "192.168.178.30")}, "192.168.178.30"},
		{[]interfaceAddress{addr("docker0", "172.17.0.1"), addr("en0", "fe80::1")}, ""},
	}
	for _, c := range cases {
		if got, _ := chooseAddress(c.addresses); got != c.want {
			t.Errorf("chooseAddress(%v) = %q, want %q", c.addresses, got, c.want)
		}
	}
}

// pairSetup is a home with a host key and an authorized_keys file, and a fast poll.
func pairSetup(t *testing.T, authorizedKeys string, mode os.FileMode) (home, hostKey, keysFile string) {
	t.Helper()
	home = testHome(t)
	previous := pairPoll
	pairPoll = 10 * time.Millisecond
	t.Cleanup(func() { pairPoll = previous })
	hostKey = filepath.Join(home, "ssh_host_ed25519_key.pub")
	public, _, _ := ed25519.GenerateKey(rand.Reader)
	os.WriteFile(hostKey, []byte(authorizedKey(public)+" root@host\n"), 0o644)
	keysFile = filepath.Join(home, ".ssh", "authorized_keys")
	if authorizedKeys != "" {
		os.MkdirAll(filepath.Dir(keysFile), 0o700)
		os.WriteFile(keysFile, []byte(authorizedKeys), mode)
	}
	return home, hostKey, keysFile
}

type cliResult struct {
	out  string
	code int
}

// startPair runs `motty-host pair` with stdin the test writes to, and waits until its code is shown.
func startPair(t *testing.T, home string, args ...string) (string, io.WriteCloser, chan cliResult) {
	t.Helper()
	stdin, writer := io.Pipe()
	done := make(chan cliResult, 1)
	go func() {
		var out bytes.Buffer
		code := run(append([]string{"pair"}, args...), stdin, &out, &out)
		done <- cliResult{out.String(), code}
	}()
	dir := filepath.Join(home, ".local", "state", "motty-host", "pairing")
	deadline := time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) {
		if names, _ := filepath.Glob(filepath.Join(dir, "*.json")); len(names) == 1 {
			return strings.TrimSuffix(filepath.Base(names[0]), ".json"), writer, done
		}
		select {
		case result := <-done:
			t.Fatalf("pair ended early (%d):\n%s", result.code, result.out)
		case <-time.After(10 * time.Millisecond):
		}
	}
	t.Fatal("pair did not start")
	return "", nil, nil
}

func startAccept(id, input string) chan cliResult {
	done := make(chan cliResult, 1)
	go func() {
		var out, errOut bytes.Buffer
		code := run([]string{"pair-accept", id}, strings.NewReader(input), &out, &errOut)
		done <- cliResult{out.String() + errOut.String(), code}
	}()
	return done
}

func waitFile(t *testing.T, path string) {
	t.Helper()
	deadline := time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) {
		if _, err := os.Stat(path); err == nil {
			return
		}
		time.Sleep(10 * time.Millisecond)
	}
	t.Fatalf("%s did not appear", path)
}

func acceptReport(t *testing.T, result cliResult) pairAcceptReport {
	t.Helper()
	var report pairAcceptReport
	if result.code != 0 || json.Unmarshal([]byte(result.out), &report) != nil {
		t.Fatalf("pair-accept (%d):\n%s", result.code, result.out)
	}
	return report
}

func TestPairAddsThePhoneKeyOnceConfirmed(t *testing.T) {
	home, hostKey, keysFile := pairSetup(t, foreignKeys, 0o644)
	id, answer, pairDone := startPair(t, home, "--address", "192.0.2.1", "--port", "2222", "--host-key", hostKey, "--text")

	data, _ := os.ReadFile(keysFile)
	if !strings.HasPrefix(string(data), foreignKeys+"\nrestrict,") || !strings.Contains(string(data), "pair-accept "+id+`" ssh-ed25519 `) {
		t.Fatalf("authorized_keys while waiting:\n%s", data)
	}

	line, blob := phoneKeyLine(t)
	input, _ := json.Marshal(pairAcceptInput{PublicKey: line, Name: "motty on Pixel 9"})
	acceptDone := startAccept(id, string(input))
	waitFile(t, filepath.Join(home, ".local", "state", "motty-host", "pairing", id+".request"))
	// One shot: the throwaway key is gone as soon as a phone used it, before anyone confirmed.
	if data, _ := os.ReadFile(keysFile); string(data) != foreignKeys+"\n" {
		t.Fatalf("authorized_keys after the phone connected:\n%s", data)
	}

	io.WriteString(answer, "y\n")
	report := acceptReport(t, <-acceptDone)
	result := <-pairDone
	if result.code != 0 {
		t.Fatalf("pair (%d):\n%s", result.code, result.out)
	}
	if !report.OK || report.Fingerprint != fingerprint(blob) || report.User == "" {
		t.Fatalf("report: %+v", report)
	}
	for _, want := range []string{"motty://pair?", "h=192.0.2.1", "p=2222", "t=ssh-ed25519", fingerprint(blob), "Accept? [y/N]", "Added the phone's key"} {
		if !strings.Contains(result.out, want) {
			t.Errorf("pair output lacks %q:\n%s", want, result.out)
		}
	}
	data, _ = os.ReadFile(keysFile)
	if want := foreignKeys + "\n" + phoneEntry(blob, "motty on Pixel 9") + "\n"; string(data) != want {
		t.Fatalf("authorized_keys:\n%s\nwant:\n%s", data, want)
	}
	if info, _ := os.Stat(keysFile); info.Mode().Perm() != 0o644 {
		t.Errorf("authorized_keys mode changed to %v", info.Mode().Perm())
	}
	if names, _ := filepath.Glob(filepath.Join(home, ".local", "state", "motty-host", "pairing", id+".*")); len(names) != 0 {
		t.Errorf("pairing files left: %v", names)
	}

	// The code is used up.
	report = acceptReport(t, <-startAccept(id, string(input)))
	if report.OK || !strings.Contains(report.Error, "no longer valid") {
		t.Fatalf("second use: %+v", report)
	}
}

func TestPairDeclinedAddsNothing(t *testing.T) {
	home, hostKey, keysFile := pairSetup(t, "", 0)
	id, answer, pairDone := startPair(t, home, "--address", "192.0.2.1", "--host-key", hostKey)
	if info, err := os.Stat(filepath.Dir(keysFile)); err != nil || info.Mode().Perm() != 0o700 {
		t.Fatalf("~/.ssh: %v %v", info, err)
	}
	if info, err := os.Stat(keysFile); err != nil || info.Mode().Perm() != 0o600 {
		t.Fatalf("authorized_keys: %v %v", info, err)
	}

	line, _ := phoneKeyLine(t)
	input, _ := json.Marshal(pairAcceptInput{PublicKey: line, Name: "someone else"})
	acceptDone := startAccept(id, string(input))
	waitFile(t, filepath.Join(home, ".local", "state", "motty-host", "pairing", id+".request"))
	io.WriteString(answer, "n\n")
	report := acceptReport(t, <-acceptDone)
	if report.OK || report.Error != "declined on the host" {
		t.Fatalf("report: %+v", report)
	}
	if result := <-pairDone; result.code != 1 || !strings.Contains(result.out, "nothing was added") {
		t.Fatalf("pair (%d):\n%s", result.code, result.out)
	}
	if data, _ := os.ReadFile(keysFile); len(data) != 0 {
		t.Fatalf("authorized_keys:\n%s", data)
	}
}

func TestPairAcceptRefusesAnExpiredCode(t *testing.T) {
	home, _, keysFile := pairSetup(t, foreignKeys, 0o600)
	expires := time.Now().Add(-time.Second).Truncate(time.Second)
	os.WriteFile(keysFile, []byte(foreignKeys+"\n"+testEntry(t, "late", expires)+"\n"), 0o600)
	state := pairingState{ID: "late", Expires: expires, AuthorizedKeys: keysFile, User: "me", Pid: os.Getpid()}
	if err := writeJSONFile(filepath.Join(home, ".local", "state", "motty-host", "pairing", "late.json"), state); err != nil {
		t.Fatal(err)
	}
	line, _ := phoneKeyLine(t)
	input, _ := json.Marshal(pairAcceptInput{PublicKey: line, Name: "pixel"})
	report := acceptReport(t, <-startAccept("late", string(input)))
	if report.OK || !strings.Contains(report.Error, "expired") {
		t.Fatalf("report: %+v", report)
	}
	if data, _ := os.ReadFile(keysFile); string(data) != foreignKeys+"\n" {
		t.Fatalf("authorized_keys:\n%s", data)
	}
}

func TestPairCleansUpExpiredEntries(t *testing.T) {
	home, hostKey, keysFile := pairSetup(t, "", 0)
	// A pairing whose `pair` was killed long ago, and its entry.
	stale := pairingState{ID: "stale", Expires: time.Now().Add(-time.Hour), AuthorizedKeys: keysFile, User: "me", Pid: 0}
	writeJSONFile(filepath.Join(home, ".local", "state", "motty-host", "pairing", "stale.json"), stale)
	os.MkdirAll(filepath.Dir(keysFile), 0o700)
	os.WriteFile(keysFile, []byte(testEntry(t, "stale", stale.Expires)+"\n"+foreignKeys), 0o600)

	out, code := runCLI(t, "", "pair", "--address", "192.0.2.1", "--host-key", hostKey, "--ttl", "300ms")
	if code != 1 || !strings.Contains(out, "expired before a phone used it") {
		t.Fatalf("pair (%d):\n%s", code, out)
	}
	if data, _ := os.ReadFile(keysFile); string(data) != foreignKeys+"\n" {
		t.Fatalf("authorized_keys:\n%s", data)
	}
	if names, _ := filepath.Glob(filepath.Join(home, ".local", "state", "motty-host", "pairing", "*")); len(names) != 1 || filepath.Base(names[0]) != "authorized_keys.lock" {
		t.Errorf("pairing files left: %v", names)
	}
}
