package main

import (
	"errors"
	"strings"
	"testing"
)

func TestMergeCodexConfigInsertsBeforeFirstTable(t *testing.T) {
	input := "model = \"gpt-5\"\napproval_policy = \"on-request\"\n\n[mcp_servers.docs]\ncommand = \"docs\"\n"
	out, err := mergeCodexConfig(input, bin)
	if err != nil {
		t.Fatal(err)
	}
	want := "model = \"gpt-5\"\napproval_policy = \"on-request\"\n\n" + codexMarker + "\n" +
		`notify = ["/home/me/.local/bin/motty-host", "hook", "codex"]` + "\n\n[mcp_servers.docs]\ncommand = \"docs\"\n"
	if out != want {
		t.Fatalf("got:\n%s\nwant:\n%s", out, want)
	}
	if !hasCodexNotify(out) {
		t.Error("hasCodexNotify = false after install")
	}
	again, err := mergeCodexConfig(out, bin)
	if err != nil || again != out {
		t.Fatalf("second install changed the file (%v):\n%s", err, again)
	}
	removed, err := mergeCodexConfig(out, "")
	if err != nil {
		t.Fatal(err)
	}
	if removed != input {
		t.Fatalf("uninstall did not restore the file:\n%q\nwant\n%q", removed, input)
	}
}

func TestMergeCodexConfigWithoutTablesOrFile(t *testing.T) {
	out, err := mergeCodexConfig("", bin)
	if err != nil {
		t.Fatal(err)
	}
	if out != codexMarker+"\n"+codexNotifyLine(bin)+"\n" {
		t.Fatalf("got %q", out)
	}
	removed, err := mergeCodexConfig(out, "")
	if err != nil || removed != "" {
		t.Fatalf("got %q, %v", removed, err)
	}

	out, err = mergeCodexConfig("model = \"o3\"\n", bin)
	if err != nil {
		t.Fatal(err)
	}
	if out != "model = \"o3\"\n\n"+codexMarker+"\n"+codexNotifyLine(bin)+"\n" {
		t.Fatalf("got %q", out)
	}
}

func TestMergeCodexConfigLeavesForeignNotify(t *testing.T) {
	inputs := []string{
		"notify = [\"python3\", \"/home/me/notify.py\"]\n",
		"notify = [\n  \"node\",\n  \"/x/notify.js\", # [comment]\n]\nmodel = \"o3\"\n",
	}
	for _, input := range inputs {
		if _, err := mergeCodexConfig(input, bin); !errors.Is(err, errForeignNotify) {
			t.Errorf("%q: want errForeignNotify, got %v", input, err)
		}
		out, err := mergeCodexConfig(input, "")
		if err != nil || out != input {
			t.Errorf("uninstall touched a foreign notify: %q, %v", out, err)
		}
		if hasCodexNotify(input) {
			t.Errorf("hasCodexNotify true for %q", input)
		}
	}
}

func TestMergeCodexConfigIgnoresNotifyInsideTables(t *testing.T) {
	input := "[tui]\nnotify = true\n"
	out, err := mergeCodexConfig(input, bin)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.HasPrefix(out, codexMarker+"\n"+codexNotifyLine(bin)+"\n\n[tui]\nnotify = true\n") {
		t.Fatalf("got %q", out)
	}
}

func TestMergeCodexConfigReplacesMovedBinary(t *testing.T) {
	out, _ := mergeCodexConfig("", "/old/motty-host")
	moved, err := mergeCodexConfig(out, bin)
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(moved, "/old/") || strings.Count(moved, "notify =") != 1 {
		t.Fatalf("got %q", moved)
	}
}

func TestCodexNotifyLineQuotesPaths(t *testing.T) {
	got := codexNotifyLine(`/Users/a "b"\motty-host`)
	want := `notify = ["/Users/a \"b\"\\motty-host", "hook", "codex"]`
	if got != want {
		t.Fatalf("got %s, want %s", got, want)
	}
}

func TestMergeCodexConfigSkipsMultiLineArrays(t *testing.T) {
	input := "projects = [\n  [\"a\", \"b\"],\n]\n\n[tui]\nnotify = true\n"
	out, err := mergeCodexConfig(input, bin)
	if err != nil {
		t.Fatal(err)
	}
	want := "projects = [\n  [\"a\", \"b\"],\n]\n\n" + codexMarker + "\n" + codexNotifyLine(bin) + "\n\n[tui]\nnotify = true\n"
	if out != want {
		t.Fatalf("got:\n%s\nwant:\n%s", out, want)
	}
}
