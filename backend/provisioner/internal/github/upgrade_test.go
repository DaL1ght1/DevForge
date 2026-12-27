package github

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"testing"

	"devforge/provisioner/internal/upgrade"
)

func TestReadRepositoryReadsTheDefaultBranch(t *testing.T) {
	archive := tarball(t,
		tarEntry{name: "acme-svc-abc/README.md", body: "# svc"},
		tarEntry{name: "acme-svc-abc/src/App.java", body: "class App {}"},
		tarEntry{name: "acme-svc-abc/link", typeflag: '2'},
	)
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repositories/7", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte(`{"id":7,"name":"svc","owner":{"login":"acme"},"default_branch":"trunk"}`))
	})
	mux.HandleFunc("GET /repos/acme/svc/commits/trunk", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte("abc"))
	})
	mux.HandleFunc("GET /repos/acme/svc/tarball/abc", func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, "http://"+r.Host+"/download", http.StatusFound)
	})
	mux.HandleFunc("GET /download", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write(archive)
	})

	snap, err := newTestClient(t, mux).ReadRepository(context.Background(), 7, TemplateLimits{MaxFiles: 10, MaxBytes: 1 << 20})
	if err != nil {
		t.Fatal(err)
	}
	if snap.Owner != "acme" || snap.Name != "svc" || snap.DefaultBranch != "trunk" || snap.CommitSHA != "abc" {
		t.Fatalf("snapshot = %+v", snap)
	}
	if len(snap.Files) != 2 || string(snap.Files["src/App.java"]) != "class App {}" {
		t.Fatalf("files = %v", snap.Files)
	}

	_, err = newTestClient(t, mux).ReadRepository(context.Background(), 7, TemplateLimits{MaxFiles: 1, MaxBytes: 1 << 20})
	if !errors.Is(err, ErrRepositoryTooLarge) {
		t.Fatalf("err = %v", err)
	}
}

func TestOpenPullRequestMovesAnExistingBranchAndReusesTheOpenPullRequest(t *testing.T) {
	var tree struct {
		BaseTree string `json:"base_tree"`
		Tree     []map[string]any
	}
	var moved map[string]any
	mux := http.NewServeMux()
	mux.HandleFunc("GET /repos/acme/svc/git/commits/abc", func(w http.ResponseWriter, _ *http.Request) {
		_, _ = w.Write([]byte(`{"sha":"abc","tree":{"sha":"t0"}}`))
	})
	mux.HandleFunc("POST /repos/acme/svc/git/blobs", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte(`{"sha":"blob1"}`))
	})
	mux.HandleFunc("POST /repos/acme/svc/git/trees", func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		_ = json.Unmarshal(body, &tree)
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte(`{"sha":"t1"}`))
	})
	mux.HandleFunc("POST /repos/acme/svc/git/commits", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusCreated)
		_, _ = w.Write([]byte(`{"sha":"c1"}`))
	})
	mux.HandleFunc("POST /repos/acme/svc/git/refs", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusUnprocessableEntity)
		_, _ = w.Write([]byte(`{"message":"Reference already exists"}`))
	})
	mux.HandleFunc("PATCH /repos/acme/svc/git/refs/heads/devforge/update-1.1.0", func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		_ = json.Unmarshal(body, &moved)
		_, _ = w.Write([]byte(`{"ref":"refs/heads/devforge/update-1.1.0"}`))
	})
	mux.HandleFunc("GET /repos/acme/svc/pulls", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("head") != "acme:devforge/update-1.1.0" {
			t.Errorf("head = %s", r.URL.Query().Get("head"))
		}
		_, _ = w.Write([]byte(`[{"number":4,"html_url":"https://github.com/acme/svc/pull/4"}]`))
	})

	snap := &Snapshot{Owner: "acme", Name: "svc", DefaultBranch: "main", CommitSHA: "abc"}
	pr, err := newTestClient(t, mux).OpenPullRequest(context.Background(), snap, PullRequestSpec{
		Branch: "devforge/update-1.1.0", Title: "t", Body: "b", CommitMessage: "m",
		Changes: []upgrade.Change{
			{Path: "pom.xml", Content: []byte("<project/>")},
			{Path: "mvnw", Content: []byte("#!/bin/sh"), Mode: 0o755},
			{Path: "logo.png", Content: []byte{0, 1}},
			{Path: "old.txt", Delete: true},
		},
	})
	if err != nil {
		t.Fatal(err)
	}
	if pr.Number != 4 || !pr.Reused {
		t.Fatalf("pr = %+v", pr)
	}
	if tree.BaseTree != "t0" || len(tree.Tree) != 4 {
		t.Fatalf("tree = %+v", tree)
	}
	byPath := map[string]map[string]any{}
	for _, e := range tree.Tree {
		byPath[e["path"].(string)] = e
	}
	if byPath["pom.xml"]["content"] != "<project/>" || byPath["mvnw"]["mode"] != "100755" {
		t.Errorf("text entries = %v", tree.Tree)
	}
	if byPath["logo.png"]["sha"] != "blob1" {
		t.Errorf("binary files go through a blob: %v", byPath["logo.png"])
	}
	if sha, ok := byPath["old.txt"]["sha"]; !ok || sha != nil {
		t.Errorf("deletions send sha null: %v", byPath["old.txt"])
	}
	if moved["sha"] != "c1" || moved["force"] != true {
		t.Errorf("branch update = %v", moved)
	}
}
