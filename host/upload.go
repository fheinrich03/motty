package main

import (
	"crypto/rand"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strings"
	"time"
	"unicode/utf8"
)

const (
	// defaultMaxUploadBytes is the size limit when the app passes none.
	defaultMaxUploadBytes = 50 << 20
	// uploadRetention is how long an upload stays on the host; older ones go on the next upload.
	uploadRetention    = 7 * 24 * time.Hour
	maxUploadNameBytes = 100
)

// uploadsDir holds what the app uploaded: <cache>/motty/uploads/<date>/<id>/<name>.
func (e *env) uploadsDir() string { return filepath.Join(e.cacheHome, "motty", "uploads") }

// safeUploadName reduces a name from the phone to one path segment of [A-Za-z0-9._-]: no spaces or
// shell characters, so the path can be pasted into an agent's prompt as is. The extension stays
// (Claude Code tells images by it).
func safeUploadName(name string) string {
	name = strings.ReplaceAll(name, "\\", "/")
	if i := strings.LastIndex(name, "/"); i >= 0 {
		name = name[i+1:]
	}
	var b strings.Builder
	for _, r := range name {
		switch {
		case r >= 'a' && r <= 'z', r >= 'A' && r <= 'Z', r >= '0' && r <= '9', r == '.', r == '-', r == '_':
			b.WriteRune(r)
		default:
			b.WriteByte('_')
		}
	}
	safe := strings.TrimLeft(b.String(), ".")
	if strings.Trim(safe, "_") == "" {
		return "file"
	}
	if len(safe) > maxUploadNameBytes {
		ext := filepath.Ext(safe)
		if len(ext) > 16 {
			ext = ""
		}
		safe = safe[:maxUploadNameBytes-len(ext)] + ext
	}
	if !utf8.ValidString(safe) {
		return "file"
	}
	return safe
}

type uploadResult struct {
	Path string `json:"path"`
	Size int64  `json:"size"`
}

var errUploadTooLarge = errors.New("file too large")

// storeUpload writes [in] to a new <date>/<id>/<name> under [root] and returns its absolute path.
// More than [maxBytes] fails and leaves nothing behind. Uploads older than uploadRetention are
// removed first.
func storeUpload(root, name string, in io.Reader, maxBytes int64, now time.Time) (uploadResult, error) {
	cleanupUploads(root, now)
	idBytes := make([]byte, 4)
	if _, err := rand.Read(idBytes); err != nil {
		return uploadResult{}, err
	}
	dir := filepath.Join(root, now.Format("2006-01-02"), hex.EncodeToString(idBytes))
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return uploadResult{}, err
	}
	final := filepath.Join(dir, safeUploadName(name))
	tmp, err := os.OpenFile(final+".part", os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0o600)
	if err != nil {
		return uploadResult{}, err
	}
	written, copyErr := io.Copy(tmp, io.LimitReader(in, maxBytes+1))
	closeErr := tmp.Close()
	switch {
	case copyErr != nil:
		err = copyErr
	case closeErr != nil:
		err = closeErr
	case written > maxBytes:
		err = fmt.Errorf("%w: the limit is %s", errUploadTooLarge, formatBytes(maxBytes))
	case written == 0:
		err = errors.New("the file is empty")
	}
	if err != nil {
		os.RemoveAll(dir)
		return uploadResult{}, err
	}
	if err := os.Rename(final+".part", final); err != nil {
		os.RemoveAll(dir)
		return uploadResult{}, err
	}
	return uploadResult{Path: final, Size: written}, nil
}

// cleanupUploads removes upload folders (<date>/<id>) last changed more than uploadRetention ago,
// then empty date folders. It never follows symlinks and ignores everything it cannot remove.
func cleanupUploads(root string, now time.Time) {
	cutoff := now.Add(-uploadRetention)
	dates, err := os.ReadDir(root)
	if err != nil {
		return
	}
	for _, date := range dates {
		if !date.IsDir() {
			continue
		}
		datePath := filepath.Join(root, date.Name())
		ids, err := os.ReadDir(datePath)
		if err != nil {
			continue
		}
		remaining := len(ids)
		for _, id := range ids {
			info, err := id.Info()
			if err != nil || info.ModTime().After(cutoff) {
				continue
			}
			if os.RemoveAll(filepath.Join(datePath, id.Name())) == nil {
				remaining--
			}
		}
		if remaining == 0 {
			os.Remove(datePath)
		}
	}
}

func formatBytes(n int64) string {
	switch {
	case n >= 1<<20:
		return fmt.Sprintf("%d MiB", n>>20)
	case n >= 1<<10:
		return fmt.Sprintf("%d KiB", n>>10)
	}
	return fmt.Sprintf("%d bytes", n)
}

func (a *app) upload(args []string) error {
	fs := a.flags("upload")
	name := fs.String("name", "", "file name as the phone knows it")
	maxBytes := fs.Int64("max-bytes", defaultMaxUploadBytes, "reject files larger than this")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if *name == "" {
		return errors.New("usage: motty-host upload --name NAME [--max-bytes N] (the file on stdin)")
	}
	if *maxBytes <= 0 || *maxBytes > defaultMaxUploadBytes*20 {
		return errors.New("--max-bytes is out of range")
	}
	result, err := storeUpload(a.env.uploadsDir(), *name, a.stdin, *maxBytes, a.now())
	if err != nil {
		return err
	}
	return a.printJSON(map[string]any{"version": jsonVersion, "path": result.Path, "size": result.Size})
}

// isUploadPath is true for a path inside the uploads folder, the only files `send --attach` pastes.
func (e *env) isUploadPath(path string) bool {
	root := e.uploadsDir() + string(filepath.Separator)
	return filepath.IsAbs(path) && filepath.Clean(path) == path && strings.HasPrefix(path, root)
}
