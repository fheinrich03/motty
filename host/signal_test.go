package main

import (
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"sync"
	"testing"
	"time"
)

func TestSendSignalPostsConstantBody(t *testing.T) {
	var (
		mu     sync.Mutex
		bodies []string
	)
	ok := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		mu.Lock()
		bodies = append(bodies, r.Method+" "+r.URL.Path+" "+string(body))
		mu.Unlock()
	}))
	defer ok.Close()
	failing := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusTooManyRequests)
	}))
	defer failing.Close()

	errs := sendSignal(newHTTPClient(), []Endpoint{{URL: ok.URL + "/upAbc123?up=1"}, {URL: failing.URL + "/upDef456"}})
	if len(errs) != 1 || !strings.Contains(errs[0].Error(), "HTTP 429") {
		t.Fatalf("errors: %v", errs)
	}
	if strings.Contains(errs[0].Error(), "upDef456") {
		t.Errorf("error leaks the topic: %v", errs[0])
	}
	if len(bodies) != 1 || bodies[0] != "POST /upAbc123 "+signalBody {
		t.Fatalf("requests: %v", bodies)
	}
}

func TestPairAndUnpair(t *testing.T) {
	e := newEnv(t.TempDir(), func(string) string { return "" })
	now := time.Date(2026, 12, 28, 0, 0, 0, 0, time.UTC)
	added, err := pair(e, "https://ntfy.sh/upAbc123?up=1", "pixel", now)
	if err != nil || !added {
		t.Fatalf("pair: %v %v", added, err)
	}
	if added, _ := pair(e, "https://ntfy.sh/upAbc123?up=1", "", now); added {
		t.Error("same endpoint added twice")
	}
	if _, err := pair(e, "ftp://example.com/x", "", now); err == nil {
		t.Error("ftp endpoint accepted")
	}
	if _, err := pair(e, "not a url", "", now); err == nil {
		t.Error("garbage endpoint accepted")
	}
	info, err := os.Stat(configFile(e))
	if err != nil || info.Mode().Perm() != 0o600 {
		t.Fatalf("config mode: %v %v", info, err)
	}
	cfg, _ := loadConfig(e)
	if len(cfg.Endpoints) != 1 || cfg.Endpoints[0].Name != "pixel" {
		t.Fatalf("config: %+v", cfg)
	}
	pair(e, "https://ntfy.example.com/upXyz", "tablet", now)
	if n, _ := unpair(e, "https://ntfy.sh/upAbc123?up=1"); n != 1 {
		t.Fatalf("unpair removed %d", n)
	}
	if n, _ := unpair(e, ""); n != 1 {
		t.Fatalf("unpair all removed %d", n)
	}
}

func TestRedact(t *testing.T) {
	if got := redact("https://ntfy.sh/upAbcdefgh123?up=1"); got != "https://ntfy.sh/upAbc…" {
		t.Fatalf("got %s", got)
	}
}
