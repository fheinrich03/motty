package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"time"
)

// signalBody is the whole push message: a constant, so ntfy and the distributor learn nothing
// beyond the fact that something happened. UnifiedPush drops empty messages, so it isn't empty.
const signalBody = "1"

const signalTimeout = 5 * time.Second

// Endpoint is a UnifiedPush endpoint of one phone, set by the app with `motty-host pair`.
type Endpoint struct {
	URL   string `json:"url"`
	Name  string `json:"name,omitempty"`
	Added string `json:"added"`
}

type config struct {
	Endpoints []Endpoint `json:"endpoints"`
}

func configFile(e *env) string { return filepath.Join(e.configDir(), "config.json") }

func loadConfig(e *env) (*config, error) {
	data, err := readOptional(configFile(e))
	if err != nil {
		return nil, err
	}
	cfg := &config{}
	if data != nil {
		if err := json.Unmarshal(data, cfg); err != nil {
			return nil, fmt.Errorf("%s: %w", configFile(e), err)
		}
	}
	return cfg, nil
}

func saveConfig(e *env, cfg *config) error {
	if cfg.Endpoints == nil {
		cfg.Endpoints = []Endpoint{}
	}
	data, err := json.MarshalIndent(cfg, "", "  ")
	if err != nil {
		return err
	}
	// The endpoint URL is what lets anyone wake the phone, so only the user may read it.
	if err := os.MkdirAll(e.configDir(), 0o700); err != nil {
		return err
	}
	return writeFileAtomic(configFile(e), append(data, '\n'), 0o600)
}

func validateEndpoint(raw string) error {
	u, err := url.Parse(raw)
	if err != nil {
		return err
	}
	if u.Scheme != "https" && u.Scheme != "http" {
		return errors.New("endpoint must be an http(s) URL")
	}
	if u.Host == "" {
		return errors.New("endpoint has no host")
	}
	return nil
}

// pair adds or renames an endpoint; it reports whether the endpoint is new.
func pair(e *env, endpoint, name string, now time.Time) (bool, error) {
	if err := validateEndpoint(endpoint); err != nil {
		return false, err
	}
	var added bool
	err := withLock(e.configDir(), "lock", func() error {
		cfg, err := loadConfig(e)
		if err != nil {
			return err
		}
		i := slices.IndexFunc(cfg.Endpoints, func(ep Endpoint) bool { return ep.URL == endpoint })
		if i >= 0 {
			if name != "" {
				cfg.Endpoints[i].Name = name
			}
		} else {
			cfg.Endpoints = append(cfg.Endpoints, Endpoint{URL: endpoint, Name: name, Added: now.UTC().Format(time.RFC3339)})
			added = true
		}
		return saveConfig(e, cfg)
	})
	return added, err
}

// unpair removes one endpoint, or all if endpoint is empty, and returns how many were removed.
func unpair(e *env, endpoint string) (int, error) {
	removed := 0
	err := withLock(e.configDir(), "lock", func() error {
		cfg, err := loadConfig(e)
		if err != nil {
			return err
		}
		before := len(cfg.Endpoints)
		cfg.Endpoints = slices.DeleteFunc(cfg.Endpoints, func(ep Endpoint) bool { return endpoint == "" || ep.URL == endpoint })
		removed = before - len(cfg.Endpoints)
		return saveConfig(e, cfg)
	})
	return removed, err
}

// sendSignal POSTs the wake signal to every endpoint in parallel and returns the failures.
func sendSignal(client *http.Client, endpoints []Endpoint) []error {
	var (
		mu     sync.Mutex
		errs   []error
		wg     sync.WaitGroup
		record = func(err error) {
			mu.Lock()
			errs = append(errs, err)
			mu.Unlock()
		}
	)
	for _, ep := range endpoints {
		wg.Add(1)
		go func() {
			defer wg.Done()
			req, err := http.NewRequest(http.MethodPost, ep.URL, strings.NewReader(signalBody))
			if err != nil {
				record(err)
				return
			}
			req.Header.Set("Content-Type", "text/plain")
			// Web Push style hints, honoured by ntfy: deliver promptly, drop if not delivered in a day.
			req.Header.Set("TTL", "86400")
			req.Header.Set("Urgency", "high")
			resp, err := client.Do(req)
			if err != nil {
				record(fmt.Errorf("%s: %w", redact(ep.URL), err))
				return
			}
			resp.Body.Close()
			if resp.StatusCode >= 300 {
				record(fmt.Errorf("%s: HTTP %d", redact(ep.URL), resp.StatusCode))
			}
		}()
	}
	wg.Wait()
	return errs
}

// redact hides the topic part of an endpoint in logs and messages: the URL is the only secret.
func redact(raw string) string {
	u, err := url.Parse(raw)
	if err != nil || u.Host == "" {
		return "<endpoint>"
	}
	path := u.Path
	if len(path) > 6 {
		path = path[:6] + "…"
	}
	return u.Scheme + "://" + u.Host + path
}

func newHTTPClient() *http.Client { return &http.Client{Timeout: signalTimeout} }
