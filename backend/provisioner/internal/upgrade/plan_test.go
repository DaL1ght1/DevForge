package upgrade

import (
	"reflect"
	"testing"
)

func files(kv ...string) []File {
	var out []File
	for i := 0; i < len(kv); i += 2 {
		out = append(out, File{Path: kv[i], Content: []byte(kv[i+1]), Mode: 0o644})
	}
	return out
}

func TestPlan(t *testing.T) {
	base := files(
		"same.txt", "same\n",
		"untouched.txt", "v1\n",
		"edited.txt", "a\nb\nc\n",
		"clash.txt", "x\n",
		"removed.txt", "r\n",
		"removed-edited.txt", "r\n",
		"deleted-by-user.txt", "d1\n",
		"logo.png", "\x00old",
	)
	theirs := files(
		"same.txt", "same\n",
		"untouched.txt", "v2\n",
		"edited.txt", "a\nb\nC\n",
		"clash.txt", "template\n",
		"deleted-by-user.txt", "d2\n",
		"logo.png", "\x00new",
		"new.txt", "fresh\n",
	)
	ours := map[string][]byte{
		"same.txt":           []byte("changed by team\n"),
		"untouched.txt":      []byte("v1\n"),
		"edited.txt":         []byte("A\nb\nc\n"),
		"clash.txt":          []byte("team\n"),
		"removed.txt":        []byte("r\n"),
		"removed-edited.txt": []byte("team\n"),
		"logo.png":           []byte("\x00team"),
	}

	got := Plan(base, theirs, ours, labels)

	byPath := map[string]Change{}
	for _, c := range got.Changes {
		byPath[c.Path] = c
	}
	if len(byPath) != 5 {
		t.Fatalf("changes = %+v", got.Changes)
	}
	if string(byPath["untouched.txt"].Content) != "v2\n" {
		t.Errorf("untouched = %q", byPath["untouched.txt"].Content)
	}
	if c := byPath["edited.txt"]; string(c.Content) != "A\nb\nC\n" || c.Conflict {
		t.Errorf("edited = %q", c.Content)
	}
	if !byPath["clash.txt"].Conflict {
		t.Error("clash must conflict")
	}
	if !byPath["removed.txt"].Delete {
		t.Error("an unedited file the template removed is deleted")
	}
	if string(byPath["new.txt"].Content) != "fresh\n" {
		t.Error("new template files are added")
	}
	if !reflect.DeepEqual(got.Kept, []string{"logo.png", "removed-edited.txt"}) {
		t.Errorf("kept = %v", got.Kept)
	}
	if !reflect.DeepEqual(got.Conflicts(), []string{"clash.txt"}) {
		t.Errorf("conflicts = %v", got.Conflicts())
	}
}
