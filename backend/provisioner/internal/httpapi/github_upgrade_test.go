package httpapi

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/github"
	"devforge/provisioner/internal/model"
)

type versionRenderer map[string][]generator.File

func (v versionRenderer) Render(_ context.Context, req model.GenerationRequest) (*generator.Project, error) {
	return &generator.Project{Files: v[req.TemplateVersion]}, nil
}

type fakeRepo struct {
	snap   *github.Snapshot
	err    error
	opened *github.PullRequestSpec
}

func (f *fakeRepo) ForInstallation(int64) (UpgradeRepository, error) { return f, nil }

func (f *fakeRepo) ReadRepository(context.Context, int64, github.TemplateLimits) (*github.Snapshot, error) {
	return f.snap, f.err
}

func (f *fakeRepo) OpenPullRequest(_ context.Context, _ *github.Snapshot, spec github.PullRequestSpec) (*github.PullRequest, error) {
	f.opened = &spec
	return &github.PullRequest{Number: 9, HTMLURL: "https://github.com/acme/orders/pull/9"}, nil
}

const upgradeBody = `{"installationId":1,"repositoryId":2,"fromVersion":"1.0.0","toVersion":"1.1.0",
 "from":{"templateName":"spring","templateVersion":"1.0.0"},"to":{"templateName":"spring","templateVersion":"1.1.0"}}`

func postUpgrade(t *testing.T, h http.Handler, body string) *httptest.ResponseRecorder {
	t.Helper()
	req := httptest.NewRequest(http.MethodPost, "/internal/github/upgrade", strings.NewReader(body))
	req.Header.Set("X-Internal-Token", "secret")
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	return rec
}

var twoVersions = versionRenderer{
	"1.0.0": {{Path: "pom.xml", Content: []byte("<v1/>\n")}, {Path: "app.yaml", Content: []byte("a: 1\n")}},
	"1.1.0": {{Path: "pom.xml", Content: []byte("<v2/>\n")}, {Path: "app.yaml", Content: []byte("a: 2\n")}},
}

func TestUpgradeOpensAPullRequestWithConflicts(t *testing.T) {
	repo := &fakeRepo{snap: &github.Snapshot{Owner: "acme", Name: "orders", Files: map[string][]byte{
		"pom.xml":  []byte("<v1/>\n"),
		"app.yaml": []byte("a: team\n"),
	}}}
	rec := postUpgrade(t, NewHandler(twoVersions, "secret", WithUpgradeRepositories(repo)), upgradeBody)

	if rec.Code != http.StatusOK {
		t.Fatalf("status %d: %s", rec.Code, rec.Body)
	}
	var resp upgradeResponse
	_ = json.Unmarshal(rec.Body.Bytes(), &resp)
	if resp.Number != 9 || resp.Changed != 2 || len(resp.Conflicts) != 1 || resp.Conflicts[0] != "app.yaml" {
		t.Fatalf("resp = %+v", resp)
	}
	if repo.opened.Branch != "devforge/update-1.1.0" || !strings.Contains(repo.opened.Body, "`app.yaml`") {
		t.Fatalf("spec = %+v", repo.opened)
	}
}

func TestUpgradeOfARepositoryThatAlreadyHasTheChanges(t *testing.T) {
	repo := &fakeRepo{snap: &github.Snapshot{Files: map[string][]byte{
		"pom.xml":  []byte("<v2/>\n"),
		"app.yaml": []byte("a: 2\n"),
	}}}
	rec := postUpgrade(t, NewHandler(twoVersions, "secret", WithUpgradeRepositories(repo)), upgradeBody)

	if rec.Code != http.StatusOK || !strings.Contains(rec.Body.String(), `"upToDate":true`) || repo.opened != nil {
		t.Fatalf("status %d: %s", rec.Code, rec.Body)
	}
}

func TestUpgradeErrors(t *testing.T) {
	missing := &fakeRepo{err: github.ErrRepositoryNotFound}
	if rec := postUpgrade(t, NewHandler(twoVersions, "secret", WithUpgradeRepositories(missing)), upgradeBody); rec.Code != http.StatusNotFound {
		t.Fatalf("missing repository: %d", rec.Code)
	}
	if rec := postUpgrade(t, NewHandler(twoVersions, "secret"), upgradeBody); rec.Code != http.StatusServiceUnavailable {
		t.Fatalf("unconfigured: %d", rec.Code)
	}
	bad := strings.Replace(upgradeBody, `"toVersion":"1.1.0"`, `"toVersion":"../x"`, 1)
	if rec := postUpgrade(t, NewHandler(twoVersions, "secret", WithUpgradeRepositories(&fakeRepo{})), bad); rec.Code != http.StatusBadRequest {
		t.Fatalf("bad version: %d", rec.Code)
	}
}
