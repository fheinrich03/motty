package main

import (
	"os"
	"path/filepath"
)

// env is everything the helper reads from its environment, so tests can run against a temp home.
type env struct {
	home       string
	configHome string // XDG_CONFIG_HOME or ~/.config
	stateHome  string // XDG_STATE_HOME or ~/.local/state
	cacheHome  string // XDG_CACHE_HOME or ~/.cache
	codexHome  string // CODEX_HOME or ~/.codex
	getenv     func(string) string
}

func currentEnv() (*env, error) {
	home, err := os.UserHomeDir()
	if err != nil {
		return nil, err
	}
	return newEnv(home, os.Getenv), nil
}

func newEnv(home string, getenv func(string) string) *env {
	e := &env{home: home, getenv: getenv}
	e.configHome = orDefault(getenv("XDG_CONFIG_HOME"), filepath.Join(home, ".config"))
	e.stateHome = orDefault(getenv("XDG_STATE_HOME"), filepath.Join(home, ".local", "state"))
	e.cacheHome = orDefault(getenv("XDG_CACHE_HOME"), filepath.Join(home, ".cache"))
	e.codexHome = orDefault(getenv("CODEX_HOME"), filepath.Join(home, ".codex"))
	return e
}

func orDefault(value, fallback string) string {
	if value == "" {
		return fallback
	}
	return value
}

// configDir holds config.json (the paired push endpoints).
func (e *env) configDir() string { return filepath.Join(e.configHome, "motty-host") }

// stateDir holds events, agent status and the hook log.
func (e *env) stateDir() string { return filepath.Join(e.stateHome, "motty-host") }

func (e *env) claudeSettings() string { return filepath.Join(e.home, ".claude", "settings.json") }

func (e *env) codexConfig() string { return filepath.Join(e.codexHome, "config.toml") }

func (e *env) opencodePlugin() string {
	return filepath.Join(e.configHome, "opencode", "plugins", "motty-host.js")
}
