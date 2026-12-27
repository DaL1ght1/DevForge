package upgrade

import (
	"strings"
	"testing"
)

var labels = Labels{Ours: "your repository", Theirs: "template 1.1.0"}

func merge(base, ours, theirs string) (string, bool) {
	out, conflict := Merge3([]byte(base), []byte(ours), []byte(theirs), labels)
	return string(out), conflict
}

func TestChangesOnDifferentLinesAreBothKept(t *testing.T) {
	got, conflict := merge("a\nb\nc\nd\n", "a\nB\nc\nd\n", "a\nb\nc\nD\n")
	if conflict || got != "a\nB\nc\nD\n" {
		t.Fatalf("got %q conflict=%v", got, conflict)
	}
}

func TestSameChangeOnBothSidesIsNotAConflict(t *testing.T) {
	got, conflict := merge("a\nb\n", "a\nx\n", "a\nx\n")
	if conflict || got != "a\nx\n" {
		t.Fatalf("got %q", got)
	}
}

func TestDifferentChangesToTheSameLineConflict(t *testing.T) {
	got, conflict := merge("a\nb\nc\n", "a\nmine\nc\n", "a\ntheirs\nc\n")
	want := "a\n<<<<<<< your repository\nmine\n=======\ntheirs\n>>>>>>> template 1.1.0\nc\n"
	if !conflict || got != want {
		t.Fatalf("got %q", got)
	}
}

func TestInsertionsAtTheEndAndAMissingFinalNewline(t *testing.T) {
	got, conflict := merge("a", "a\nmine", "a")
	if conflict || got != "a\nmine" {
		t.Fatalf("got %q", got)
	}
	got, conflict = merge("", "x", "y")
	if !conflict || !strings.HasSuffix(got, "y\n>>>>>>> template 1.1.0\n") {
		t.Fatalf("got %q", got)
	}
}

func TestDeletionsAndAdditions(t *testing.T) {
	got, conflict := merge("a\nb\nc\n", "a\nc\n", "a\nb\nc\nd\n")
	if conflict || got != "a\nc\nd\n" {
		t.Fatalf("got %q", got)
	}
}
