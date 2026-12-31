package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/base64"
	"encoding/binary"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"time"
)

// pairMarker starts the comment of every authorized_keys entry motty-host writes for QR pairing:
// motty-host-pair:<id>:<expiry as Unix seconds>. Cleanup only ever touches lines in exactly the
// format pairEntry writes, so a key the user added by hand is never removed.
const pairMarker = "motty-host-pair"

// expiryLayout is OpenSSH's expiry-time in local time. The UTC form ("...Z") is newer than the
// option itself, so the local form works with every sshd that knows expiry-time (OpenSSH 7.7+).
const expiryLayout = "20060102150405"

var pairEntryPattern = regexp.MustCompile(
	`^restrict,expiry-time="[0-9]{14}",command="[^"]* pair-accept ([a-z0-9]+)" ssh-ed25519 [A-Za-z0-9+/]+=* ` +
		pairMarker + `:([a-z0-9]+):([0-9]+)$`)

// pairEntry is the throwaway key's authorized_keys line: no pty, forwarding or shell (restrict),
// only `bin pair-accept id` whatever the client asks for, and refused by sshd after expires.
func pairEntry(id string, expires time.Time, bin string, publicKey []byte) string {
	return fmt.Sprintf(`restrict,expiry-time="%s",command="%s pair-accept %s" %s %s:%s:%d`,
		expires.Local().Format(expiryLayout), bin, id, authorizedKey(publicKey), pairMarker, id, expires.Unix())
}

// parsePairEntry returns the pairing id and expiry of a line pairEntry wrote.
func parsePairEntry(line string) (string, time.Time, bool) {
	m := pairEntryPattern.FindStringSubmatch(strings.TrimRight(line, "\r\n"))
	if m == nil || m[1] != m[2] {
		return "", time.Time{}, false
	}
	seconds, err := strconv.ParseInt(m[3], 10, 64)
	if err != nil {
		return "", time.Time{}, false
	}
	return m[1], time.Unix(seconds, 0), true
}

// removePairEntries drops the pairing entries for which drop returns true and keeps every other
// line byte for byte. It returns the new content and how many lines it removed.
func removePairEntries(data []byte, drop func(id string, expires time.Time) bool) ([]byte, int) {
	var out bytes.Buffer
	removed := 0
	for _, line := range bytes.SplitAfter(data, []byte("\n")) {
		if id, expires, ok := parsePairEntry(string(line)); ok && drop(id, expires) {
			removed++
			continue
		}
		out.Write(line)
	}
	return out.Bytes(), removed
}

// appendLine adds line to data, starting a new line first if data does not end with one.
func appendLine(data []byte, line string) []byte {
	out := append([]byte{}, data...)
	if len(out) > 0 && out[len(out)-1] != '\n' {
		out = append(out, '\n')
	}
	return append(out, line+"\n"...)
}

// hasKey tells whether a line of data authorizes the key blob, whatever its options or comment.
func hasKey(data []byte, blob []byte) bool {
	encoded := base64.StdEncoding.EncodeToString(blob)
	for _, line := range strings.Split(string(data), "\n") {
		for _, field := range strings.Fields(line) {
			if field == encoded {
				return true
			}
		}
	}
	return false
}

// ed25519Blob is a public key in the SSH wire format: string "ssh-ed25519", string key.
func ed25519Blob(publicKey []byte) []byte {
	var blob []byte
	for _, part := range [][]byte{[]byte("ssh-ed25519"), publicKey} {
		blob = binary.BigEndian.AppendUint32(blob, uint32(len(part)))
		blob = append(blob, part...)
	}
	return blob
}

func authorizedKey(publicKey []byte) string {
	return "ssh-ed25519 " + base64.StdEncoding.EncodeToString(ed25519Blob(publicKey))
}

// fingerprint is OpenSSH's SHA256 fingerprint of a key blob.
func fingerprint(blob []byte) string {
	sum := sha256.Sum256(blob)
	return "SHA256:" + base64.RawStdEncoding.EncodeToString(sum[:])
}

var errBadPhoneKey = errors.New("not an ssh-ed25519 public key")

// parsePhoneKey reads the phone's public key line ("ssh-ed25519 AAAA... [comment]") and returns
// its blob. Only an Ed25519 key is accepted; the line is never written as sent.
func parsePhoneKey(line string) ([]byte, error) {
	if strings.ContainsAny(line, "\r\n\x00") {
		return nil, errBadPhoneKey
	}
	fields := strings.Fields(line)
	if len(fields) < 2 || fields[0] != "ssh-ed25519" {
		return nil, errBadPhoneKey
	}
	blob, err := base64.StdEncoding.DecodeString(fields[1])
	if err != nil {
		return nil, errBadPhoneKey
	}
	var parts [][]byte
	rest := blob
	for len(rest) > 0 {
		if len(rest) < 4 {
			return nil, errBadPhoneKey
		}
		n := binary.BigEndian.Uint32(rest)
		if uint64(n) > uint64(len(rest)-4) {
			return nil, errBadPhoneKey
		}
		parts = append(parts, rest[4:4+n])
		rest = rest[4+n:]
	}
	if len(parts) != 2 || string(parts[0]) != "ssh-ed25519" || len(parts[1]) != 32 {
		return nil, errBadPhoneKey
	}
	return blob, nil
}

var unsafeComment = regexp.MustCompile(`[^A-Za-z0-9._-]+`)

// phoneEntry is the authorized_keys line for an accepted phone key: the key alone, no options,
// like a key added by hand, with a comment built only from safe characters.
func phoneEntry(blob []byte, name string) string {
	comment := strings.Trim(unsafeComment.ReplaceAllString(name, "-"), "-")
	if len(comment) > 40 {
		comment = comment[:40]
	}
	if comment == "" {
		comment = "phone"
	}
	return "ssh-ed25519 " + base64.StdEncoding.EncodeToString(blob) + " " + comment + "@motty"
}

// editAuthorizedKeys changes the authorized_keys file at path under a lock, atomically (temp file
// and rename), keeping its mode. A missing ~/.ssh is created with mode 0700, a new file with 0600.
func editAuthorizedKeys(lockDir, path string, change func([]byte) ([]byte, error)) error {
	return withLock(lockDir, "authorized_keys.lock", func() error {
		data, err := readOptional(path)
		if err != nil {
			return err
		}
		out, err := change(data)
		if err != nil || bytes.Equal(out, data) {
			return err
		}
		if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
			return err
		}
		return writeFileAtomic(path, out, 0o600)
	})
}
