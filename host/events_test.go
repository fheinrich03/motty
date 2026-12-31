package main

import (
	"strings"
	"testing"
	"time"
)

type fakeClock struct{ t time.Time }

func (c *fakeClock) now() time.Time { return c.t }

func newTestStore(t *testing.T) (*store, *fakeClock) {
	clock := &fakeClock{time.Date(2026, 12, 28, 12, 0, 0, 0, time.UTC)}
	return &store{dir: t.TempDir(), now: clock.now}, clock
}

func TestRecordStoresNotifyEventsOnly(t *testing.T) {
	s, clock := newTestStore(t)
	pane := Tmux{Session: "work", Window: "1", Pane: "%3"}
	added, err := s.record(Event{Agent: "claude", Category: categoryTaskStarted, AgentSession: "a", Tmux: pane})
	if err != nil || added {
		t.Fatalf("task_started stored as event: %v %v", added, err)
	}
	clock.t = clock.t.Add(time.Minute)
	added, err = s.record(Event{Agent: "claude", Category: categoryTaskComplete, AgentSession: "a", Cwd: "/src/motty", Message: "done", Tmux: pane})
	if err != nil || !added {
		t.Fatalf("task_complete not stored: %v %v", added, err)
	}
	events, err := s.eventsAfter("", 0)
	if err != nil || len(events) != 1 {
		t.Fatalf("events: %v %v", events, err)
	}
	ev := events[0]
	if ev.Project != "motty" || ev.Tmux != pane || ev.Time != "2026-12-28T12:01:00Z" || ev.ID == "" {
		t.Errorf("event: %+v", ev)
	}
	statuses, err := s.statuses()
	if err != nil || len(statuses) != 1 || statuses[0].Status != statusDone {
		t.Fatalf("statuses: %+v %v", statuses, err)
	}
}

func TestRecordDropsQuickDuplicates(t *testing.T) {
	s, clock := newTestStore(t)
	ev := Event{Agent: "opencode", Category: categoryTaskComplete, AgentSession: "ses", Tmux: Tmux{Pane: "%1"}}
	if added, _ := s.record(ev); !added {
		t.Fatal("first event not stored")
	}
	clock.t = clock.t.Add(time.Second)
	if added, _ := s.record(ev); added {
		t.Fatal("duplicate within a second stored")
	}
	clock.t = clock.t.Add(time.Minute)
	if added, _ := s.record(ev); !added {
		t.Fatal("event a minute later dropped")
	}
}

func TestEventIDsIncreaseAndFilter(t *testing.T) {
	s, clock := newTestStore(t)
	for i := range 5 {
		// Same clock for all: IDs must still increase.
		if _, err := s.record(Event{Agent: "codex", Category: categoryTaskComplete, AgentSession: string(rune('a' + i)), Tmux: Tmux{Pane: "%1"}}); err != nil {
			t.Fatal(err)
		}
	}
	_ = clock
	all, _ := s.eventsAfter("", 0)
	if len(all) != 5 {
		t.Fatalf("got %d events", len(all))
	}
	for i := 1; i < len(all); i++ {
		if all[i].ID <= all[i-1].ID {
			t.Fatalf("IDs not increasing: %s then %s", all[i-1].ID, all[i].ID)
		}
	}
	after, _ := s.eventsAfter(all[2].ID, 0)
	if len(after) != 2 || after[0].ID != all[3].ID {
		t.Fatalf("after: %+v", after)
	}
	limited, _ := s.eventsAfter("", 2)
	if len(limited) != 2 || limited[1].ID != all[4].ID {
		t.Fatalf("limit keeps the newest: %+v", limited)
	}
	none, _ := s.eventsAfter(all[4].ID, 0)
	if none == nil || len(none) != 0 {
		t.Fatalf("want empty, non-nil slice, got %#v", none)
	}
}

func TestRecordKeepsLastEvents(t *testing.T) {
	s, clock := newTestStore(t)
	for i := range keepEvents + 10 {
		clock.t = clock.t.Add(time.Minute)
		if _, err := s.record(Event{Agent: "claude", Category: categoryTaskComplete, AgentSession: "x", Message: strings.Repeat("m", i%3), Tmux: Tmux{Pane: "%1"}}); err != nil {
			t.Fatal(err)
		}
	}
	all, _ := s.eventsAfter("", 0)
	if len(all) != keepEvents {
		t.Fatalf("kept %d events", len(all))
	}
}

func TestTruncate(t *testing.T) {
	long := strings.Repeat("ä", 300)
	got := truncate(long)
	if n := len([]rune(got)); n != maxMessageRunes {
		t.Fatalf("got %d runes", n)
	}
	if truncate("  a\n\nb  ") != "a b" {
		t.Fatal("whitespace not collapsed")
	}
}

// TestStatusKeepsDetailsAcrossEvents: the last answer, model and prompt survive later events,
// and a pending approval survives only into its Notification, which then names the command.
func TestStatusKeepsDetailsAcrossEvents(t *testing.T) {
	s, clock := newTestStore(t)
	pane := Tmux{Session: "work", Window: "1", Pane: "%3"}
	step := func(ev Event) {
		t.Helper()
		ev.Agent, ev.AgentSession, ev.Tmux = "claude", "a", pane
		clock.t = clock.t.Add(10 * time.Second)
		if _, err := s.record(ev); err != nil {
			t.Fatal(err)
		}
	}
	status := func() AgentStatus {
		t.Helper()
		st, err := s.readStatus("claude", "a")
		if err != nil || st == nil {
			t.Fatalf("status: %v %v", st, err)
		}
		return *st
	}

	step(Event{Category: categorySessionStart, Model: "claude-opus-5-5"})
	if st := status(); st.Status != statusIdle || st.Model != "claude-opus-5-5" {
		t.Fatalf("after start: %+v", st)
	}
	step(Event{Category: categoryTaskStarted, Message: "fix the build", Prompt: "fix the build"})
	step(Event{Category: categoryTaskComplete, Message: "Fixed.", LastReply: "Fixed.\n\nThe build passes."})
	approval := &Approval{ID: "r1", Tool: "Bash", Detail: "make build"}
	step(Event{Category: categoryApprovalPending, Message: approval.summary(), Approval: approval})
	if st := status(); st.Status != statusWaitingApproval || st.Approval == nil || st.Approval.ID != "r1" || st.LastReply != "Fixed.\n\nThe build passes." || st.Prompt != "fix the build" || st.Model != "claude-opus-5-5" {
		t.Fatalf("after permission request: %+v", st)
	}
	if events, _ := s.eventsAfter("", 0); len(events) != 1 {
		t.Fatalf("permission request woke the phone: %+v", events)
	}
	step(Event{Category: categoryApprovalRequired, Message: "Claude needs your permission"})
	st := status()
	if st.Approval == nil || st.Approval.ID != "r1" || st.Message != "Bash: make build" {
		t.Fatalf("approval lost in notification: %+v", st)
	}
	events, _ := s.eventsAfter("", 0)
	if len(events) != 2 || events[1].Message != "Bash: make build" {
		t.Fatalf("notification event: %+v", events)
	}
	step(Event{Category: categoryTaskComplete, Message: "Done."})
	if st := status(); st.Approval != nil || st.LastReply != "Fixed.\n\nThe build passes." {
		t.Fatalf("after stop: %+v", st)
	}
	step(Event{Category: categorySessionStart, End: true})
	if st, _ := s.readStatus("claude", "a"); st != nil {
		t.Fatalf("status kept after SessionEnd: %+v", st)
	}
}
