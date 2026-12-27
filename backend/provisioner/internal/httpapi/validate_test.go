package httpapi

import (
	"archive/zip"
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	"devforge/provisioner/internal/generator"
)

func archive(t *testing.T, files map[string]string) []byte {
	t.Helper()
	var buf bytes.Buffer
	w := zip.NewWriter(&buf)
	for name, content := range files {
		f, err := w.Create(name)
		if err != nil {
			t.Fatal(err)
		}
		if _, err := f.Write([]byte(content)); err != nil {
			t.Fatal(err)
		}
	}
	if err := w.Close(); err != nil {
		t.Fatal(err)
	}
	return buf.Bytes()
}

func validate(t *testing.T, token, folder string, body []byte) *httptest.ResponseRecorder {
	t.Helper()
	req := httptest.NewRequest(http.MethodPost, "/internal/validate?folder="+folder, bytes.NewReader(body))
	req.Header.Set("X-Internal-Token", token)
	rec := httptest.NewRecorder()
	NewHandler(&fakeRenderer{}, "s").ServeHTTP(rec, req)
	return rec
}

const manifest = `schemaVersion: 2
name: team
version: 1.0.0
language: GO
framework: GIN
buildTool: GO_MODULES
description: Team template
`

func TestValidateReportsIssues(t *testing.T) {
	rec := validate(t, "s", "team", archive(t, map[string]string{
		"template.yaml":     manifest,
		"base/main.go.tmpl": "[[ .Vars.MISSING ]]",
	}))

	if rec.Code != http.StatusOK {
		t.Fatalf("status %d: %s", rec.Code, rec.Body)
	}
	var report generator.Report
	if err := json.Unmarshal(rec.Body.Bytes(), &report); err != nil {
		t.Fatal(err)
	}
	if report.Valid() || len(report.Issues) == 0 || report.Files != 2 {
		t.Fatalf("unexpected report %+v", report)
	}
}

func TestValidateAcceptsAGoodTemplate(t *testing.T) {
	rec := validate(t, "s", "team", archive(t, map[string]string{
		"template.yaml":     manifest,
		"base/main.go.tmpl": "package main // [[ .ServiceName ]]",
	}))

	var report generator.Report
	_ = json.Unmarshal(rec.Body.Bytes(), &report)
	if rec.Code != http.StatusOK || !report.Valid() || report.Profiles != 1 {
		t.Fatalf("status %d, report %+v", rec.Code, report)
	}
}

func TestValidateRejectsBadRequests(t *testing.T) {
	good := archive(t, map[string]string{"template.yaml": manifest})
	cases := []struct {
		name, token, folder string
		body                []byte
		want                int
	}{
		{"token", "wrong", "team", good, http.StatusUnauthorized},
		{"folder", "s", "../etc", good, http.StatusBadRequest},
		{"zip", "s", "team", []byte("not a zip"), http.StatusBadRequest},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if rec := validate(t, tc.token, tc.folder, tc.body); rec.Code != tc.want {
				t.Fatalf("status %d, want %d", rec.Code, tc.want)
			}
		})
	}
}
