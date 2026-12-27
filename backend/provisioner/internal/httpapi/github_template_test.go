package httpapi

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"devforge/provisioner/internal/github"
)

type fakeFetcher struct {
	got  fetchRequest
	data []byte
	err  error
}

func (f *fakeFetcher) FetchTemplate(_ context.Context, installationID int64, owner, repo, ref, folder string) ([]byte, string, error) {
	f.got = fetchRequest{installationID, owner, repo, ref, folder}
	return f.data, "abc123", f.err
}

func fetch(t *testing.T, h http.Handler, token, body string) *httptest.ResponseRecorder {
	t.Helper()
	req := httptest.NewRequest(http.MethodPost, "/internal/github/template", strings.NewReader(body))
	req.Header.Set("X-Internal-Token", token)
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	return rec
}

func TestGithubTemplateReturnsTheZipAndCommit(t *testing.T) {
	f := &fakeFetcher{data: []byte("PK")}
	rec := fetch(t, NewHandler(&fakeRenderer{}, "s", WithTemplateFetcher(f)), "s",
		`{"installationId":7,"owner":"acme","repo":"templates","ref":"main","path":"svc"}`)

	if rec.Code != http.StatusOK || rec.Body.String() != "PK" {
		t.Fatalf("got %d %q", rec.Code, rec.Body.String())
	}
	if rec.Header().Get("X-Commit-Sha") != "abc123" || f.got.Path != "svc" || f.got.InstallationID != 7 {
		t.Fatalf("unexpected call %+v / %v", f.got, rec.Header())
	}
}

func TestGithubTemplateErrors(t *testing.T) {
	valid := `{"installationId":7,"owner":"acme","repo":"t","ref":"","path":""}`
	cases := map[string]struct {
		opts  []Option
		token string
		body  string
		want  int
	}{
		"bad token":      {[]Option{WithTemplateFetcher(&fakeFetcher{})}, "x", valid, http.StatusUnauthorized},
		"not configured": {nil, "s", valid, http.StatusServiceUnavailable},
		"bad owner": {[]Option{WithTemplateFetcher(&fakeFetcher{})}, "s",
			`{"installationId":7,"owner":"a/b","repo":"t"}`, http.StatusBadRequest},
		"missing ref": {[]Option{WithTemplateFetcher(&fakeFetcher{err: github.ErrRefNotFound})}, "s", valid, http.StatusNotFound},
		"no manifest": {[]Option{WithTemplateFetcher(&fakeFetcher{err: github.ErrTemplateNotFound})}, "s", valid, http.StatusUnprocessableEntity},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			rec := fetch(t, NewHandler(&fakeRenderer{}, "s", tc.opts...), tc.token, tc.body)
			if rec.Code != tc.want {
				t.Fatalf("got %d (%s), want %d", rec.Code, rec.Body.String(), tc.want)
			}
		})
	}
}
