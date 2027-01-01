package cli

import (
	"archive/zip"
	"bytes"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"devforge/provisioner/internal/generator"
)

const testToken = "dfp_testtokentesttokentesttoken"

type fakeAPI struct {
	t        *testing.T
	created  ServiceRequest
	uploaded []string
	polls    atomic.Int32
}

func (f *fakeAPI) handler() http.Handler {
	mux := http.NewServeMux()
	auth := func(next http.HandlerFunc) http.HandlerFunc {
		return func(w http.ResponseWriter, r *http.Request) {
			if r.Header.Get("Authorization") != "Bearer "+testToken {
				w.WriteHeader(http.StatusUnauthorized)
				return
			}
			next(w, r)
		}
	}
	write := func(w http.ResponseWriter, v any) {
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(v)
	}
	mux.HandleFunc("POST /api/v1/users/current", auth(func(w http.ResponseWriter, _ *http.Request) {
		write(w, User{Username: "ada", Email: "ada@example.com"})
	}))
	mux.HandleFunc("GET /api/v1/workspaces", auth(func(w http.ResponseWriter, _ *http.Request) {
		write(w, []Workspace{{ID: "ws-1", Name: "Acme", Role: "ADMIN"}})
	}))
	mux.HandleFunc("GET /api/v1/templates", auth(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("page") == "0" {
			write(w, map[string]any{
				"content": []Template{{ID: "11111111-1111-1111-1111-111111111111", Name: "Spring Boot"}},
				"page":    map[string]int{"number": 0, "totalPages": 2},
			})
			return
		}
		write(w, map[string]any{
			"content": []Template{{ID: "22222222-2222-2222-2222-222222222222", Name: "Go Chi"}},
			"page":    map[string]int{"number": 1, "totalPages": 2},
		})
	}))
	mux.HandleFunc("GET /api/v1/templates/{id}/versions", auth(func(w http.ResponseWriter, _ *http.Request) {
		write(w, []Version{
			{ID: "v2", Version: "2.0.0", Status: "DRAFT"},
			{ID: "v1", Version: "1.0.0", Status: "PUBLISHED", Active: true},
		})
	}))
	mux.HandleFunc("POST /api/v1/services", auth(func(w http.ResponseWriter, r *http.Request) {
		if err := json.NewDecoder(r.Body).Decode(&f.created); err != nil {
			f.t.Error(err)
		}
		if f.created.Name == "bad" {
			w.WriteHeader(http.StatusBadRequest)
			write(w, map[string]any{"message": "Validation failed", "validationErrors": map[string]string{"name": "too short"}})
			return
		}
		write(w, Service{ID: "svc-1", Name: f.created.Name, Status: "CREATING"})
	}))
	mux.HandleFunc("GET /api/v1/services/{id}", auth(func(w http.ResponseWriter, _ *http.Request) {
		if f.polls.Add(1) < 2 {
			write(w, Service{ID: "svc-1", Name: "orders", Status: "CREATING"})
			return
		}
		write(w, Service{ID: "svc-1", Name: "orders", Status: "PUSHED", RepositoryURL: "https://github.com/acme/orders"})
	}))
	mux.HandleFunc("POST /api/v1/workspaces/{ws}/templates/upload", auth(func(w http.ResponseWriter, r *http.Request) {
		file, _, err := r.FormFile("file")
		if err != nil {
			f.t.Fatal(err)
		}
		data, _ := io.ReadAll(file)
		zr, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
		if err != nil {
			f.t.Fatal(err)
		}
		for _, zf := range zr.File {
			f.uploaded = append(f.uploaded, zf.Name)
		}
		write(w, map[string]any{
			"template": Template{Name: "Mine"},
			"version":  Version{Version: "0.1.0"},
		})
	}))
	return mux
}

func setup(t *testing.T) (*fakeAPI, string) {
	t.Helper()
	t.Setenv("DEVFORGE_CONFIG", filepath.Join(t.TempDir(), "config.json"))
	t.Setenv("DEVFORGE_URL", "")
	t.Setenv("DEVFORGE_TOKEN", "")
	api := &fakeAPI{t: t}
	srv := httptest.NewServer(api.handler())
	t.Cleanup(srv.Close)
	return api, srv.URL + "/api/v1"
}

func run(t *testing.T, stdin string, args ...string) (string, error) {
	t.Helper()
	var out, errOut bytes.Buffer
	root := NewRoot("test", strings.NewReader(stdin), &out, &errOut)
	root.SetArgs(args)
	err := root.Execute()
	return out.String() + errOut.String(), err
}

func login(t *testing.T, url string) {
	t.Helper()
	if _, err := run(t, testToken+"\n", "login", "--url", url, "--token-stdin"); err != nil {
		t.Fatal(err)
	}
}

func TestLoginSavesAPrivateConfig(t *testing.T) {
	_, url := setup(t)
	out, err := run(t, testToken+"\n", "login", "--url", url+"/", "--token-stdin")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(out, "Signed in as ada in Acme") {
		t.Fatalf("unexpected output %q", out)
	}
	cfg, err := LoadConfig()
	if err != nil || cfg.Token != testToken || cfg.URL != url {
		t.Fatalf("config %+v, %v", cfg, err)
	}
	path, _ := configPath()
	if info, err := os.Stat(path); err != nil {
		t.Fatal(err)
	} else if mode := info.Mode().Perm(); mode&0o077 != 0 && os.PathSeparator == '/' {
		t.Fatalf("config is readable by others: %v", mode)
	}

	out, err = run(t, "", "whoami")
	if err != nil || !strings.Contains(out, "Workspace: Acme (admin)") {
		t.Fatalf("whoami %q, %v", out, err)
	}
}

func TestLoginRejectsWrongTokens(t *testing.T) {
	_, url := setup(t)
	if _, err := run(t, "ghp_nope\n", "login", "--url", url, "--token-stdin"); err == nil || !strings.Contains(err.Error(), "dfp_") {
		t.Fatalf("expected a prefix error, got %v", err)
	}
	if _, err := run(t, "dfp_wrong\n", "login", "--url", url, "--token-stdin"); err == nil || !strings.Contains(err.Error(), "rejected") {
		t.Fatalf("expected a rejection, got %v", err)
	}
	if path, _ := configPath(); fileExists(path) {
		t.Fatal("a rejected token must not be saved")
	}
}

func TestEnvironmentOverridesForCI(t *testing.T) {
	_, url := setup(t)
	t.Setenv("DEVFORGE_URL", url)
	t.Setenv("DEVFORGE_TOKEN", testToken)
	if out, err := run(t, "", "whoami"); err != nil || !strings.Contains(out, "ada") {
		t.Fatalf("whoami %q, %v", out, err)
	}
}

func TestNewResolvesTheTemplateAndWaits(t *testing.T) {
	api, url := setup(t)
	login(t, url)
	pollEvery = 10 * time.Millisecond
	t.Cleanup(func() { pollEvery = 2 * time.Second })
	var out, errOut bytes.Buffer
	root := NewRoot("test", strings.NewReader(""), &out, &errOut)
	root.SetArgs([]string{"new", "orders", "-t", "go chi", "--var", "BASE_PACKAGE=com.acme", "--feature", "database=postgresql,postgresql", "--feature", "messaging=", "--wait"})
	if err := root.Execute(); err != nil {
		t.Fatal(err, errOut.String())
	}
	got := api.created
	if got.TemplateVersionID != "v1" || got.WorkspaceID != "ws-1" || got.Variables["BASE_PACKAGE"] != "com.acme" {
		t.Fatalf("request %+v", got)
	}
	if len(got.Features["database"]) != 1 || got.Features["messaging"] == nil || len(got.Features["messaging"]) != 0 {
		t.Fatalf("features %+v", got.Features)
	}
	if !strings.Contains(out.String(), "https://github.com/acme/orders") {
		t.Fatalf("output %q", out.String())
	}
}

func TestNewReportsValidationErrors(t *testing.T) {
	_, url := setup(t)
	login(t, url)
	_, err := run(t, "", "new", "bad", "-t", "Spring Boot")
	if err == nil || !strings.Contains(err.Error(), "name: too short") {
		t.Fatalf("expected field errors, got %v", err)
	}
	if _, err := run(t, "", "new", "x", "-t", "Nope"); err == nil || !strings.Contains(err.Error(), "no template called") {
		t.Fatalf("expected unknown template, got %v", err)
	}
	if _, err := run(t, "", "new", "x", "-t", "Spring Boot", "--version", "9.9.9"); err == nil {
		t.Fatal("expected a missing version error")
	}
	if _, err := run(t, "", "new", "x", "-t", "Spring Boot", "--var", "novalue"); err == nil {
		t.Fatal("expected a --var error")
	}
}

func TestTemplatePushZipsTheFolder(t *testing.T) {
	api, url := setup(t)
	login(t, url)
	dir := filepath.Join(t.TempDir(), "mine")
	mustWrite(t, filepath.Join(dir, "template.yaml"), "name: Mine\n")
	mustWrite(t, filepath.Join(dir, "src", "main.go"), "package main\n")
	mustWrite(t, filepath.Join(dir, ".git", "HEAD"), "ref\n")

	out, err := run(t, "", "template", "push", dir, "--no-validate")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(out, "Uploaded Mine 0.1.0 to Acme (2 files)") {
		t.Fatalf("output %q", out)
	}
	want := []string{"mine/src/main.go", "mine/template.yaml"}
	if strings.Join(api.uploaded, ",") != strings.Join(want, ",") {
		t.Fatalf("zip entries %v, want %v", api.uploaded, want)
	}
}

func TestZipTemplateEnforcesLimits(t *testing.T) {
	dir := t.TempDir()
	mustWrite(t, filepath.Join(dir, "a"), "1")
	mustWrite(t, filepath.Join(dir, "b"), "2")
	if _, _, err := ZipTemplate(dir, generator.Limits{MaxFiles: 1, MaxBytes: 100}); err == nil {
		t.Fatal("expected the file limit to apply")
	}
	first, _, _ := ZipTemplate(dir, generator.DefaultLimits)
	second, _, _ := ZipTemplate(dir, generator.DefaultLimits)
	if !bytes.Equal(first, second) {
		t.Fatal("archives should be identical for identical folders")
	}
}

func TestValidateUsesTheGeneratorRules(t *testing.T) {
	dir := filepath.Join(t.TempDir(), "broken")
	mustWrite(t, filepath.Join(dir, "template.yaml"), "name: broken\n")
	out, err := run(t, "", "validate", dir)
	if err == nil || !strings.Contains(out, "error") {
		t.Fatalf("expected validation errors, got %q, %v", out, err)
	}
	if _, err := run(t, "", "validate", t.TempDir()); err == nil || !strings.Contains(err.Error(), "template.yaml") {
		t.Fatalf("expected a missing manifest error, got %v", err)
	}
	repoTemplate := filepath.Join("..", "..", "..", "templates", "spring_Boot_Maven")
	if fileExists(filepath.Join(repoTemplate, "template.yaml")) {
		if out, err := run(t, "", "validate", repoTemplate); err != nil {
			t.Fatalf("a repository template should be valid: %v\n%s", err, out)
		}
	}
}

func TestCommandsNeedALogin(t *testing.T) {
	setup(t)
	if _, err := run(t, "", "list"); err == nil || !strings.Contains(err.Error(), "devforge login") {
		t.Fatalf("expected a login hint, got %v", err)
	}
}

func mustWrite(t *testing.T, path, content string) {
	t.Helper()
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, []byte(content), 0o644); err != nil {
		t.Fatal(err)
	}
}

func fileExists(path string) bool {
	_, err := os.Stat(path)
	return err == nil
}
