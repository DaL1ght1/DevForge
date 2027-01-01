package kafka

import (
	"context"
	"net/http"
	"reflect"
	"strings"
	"sync"
	"testing"

	gh "github.com/google/go-github/v92/github"

	"devforge/provisioner/internal/generator"
	"devforge/provisioner/internal/git"
	"devforge/provisioner/internal/model"
)

type settingsClient struct {
	*fakeClient
	protectErr error

	mu       sync.Mutex
	calls    []string
	protects []bool
}

func (s *settingsClient) record(call string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.calls = append(s.calls, call)
}

func (s *settingsClient) LicenseText(_ context.Context, key string, year int, holder string) (string, error) {
	s.record("license " + key)
	return key + " license, " + holder, nil
}

func (s *settingsClient) SetDefaultBranch(_ context.Context, owner, repo, branch string) error {
	s.record("branch " + owner + "/" + repo + " " + branch)
	return nil
}

func (s *settingsClient) ReplaceTopics(_ context.Context, _, _ string, topics []string) error {
	s.record("topics " + strings.Join(topics, ","))
	return nil
}

func (s *settingsClient) ProtectBranch(_ context.Context, _, _, branch string, codeOwners bool) error {
	s.record("protect " + branch)
	s.protects = append(s.protects, codeOwners)
	return s.protectErr
}

func extrasRequest() model.ProvisionRequest {
	req := request("x1", 100, "acme", model.OwnerTypeOrganization)
	req.Extras = &model.RepositoryExtras{
		DefaultBranch:        "trunk",
		ProtectDefaultBranch: true,
		Topics:               []string{"java", "payments"},
		License:              "mit",
		LicenseHolder:        "Acme Corp",
		CodeOwners:           []string{"alice", "bob"},
	}
	return req
}

func TestExtraFilesAreAddedUnlessTheTemplateHasThem(t *testing.T) {
	client := &settingsClient{fakeClient: &fakeClient{}}
	w := newTestWorker(t, Dependencies{})
	project := &generator.Project{Files: []generator.File{{Path: "README.md"}}}

	warnings := w.addExtraFiles(context.Background(), client, extrasRequest(), project)

	if len(warnings) != 0 {
		t.Fatalf("warnings = %v", warnings)
	}
	byPath := map[string]string{}
	for _, f := range project.Files {
		byPath[f.Path] = string(f.Content)
	}
	if byPath[".github/CODEOWNERS"] != "* @alice @bob\n" || byPath["LICENSE"] != "mit license, Acme Corp" {
		t.Fatalf("files = %v", byPath)
	}

	shipped := &generator.Project{Files: []generator.File{{Path: "LICENSE", Content: []byte("own")}, {Path: ".github/CODEOWNERS"}}}
	w.addExtraFiles(context.Background(), client, extrasRequest(), shipped)
	if len(shipped.Files) != 2 || string(shipped.Files[0].Content) != "own" {
		t.Fatalf("template files were replaced: %+v", shipped.Files)
	}
}

func TestSettingsAreAppliedAfterThePushAndFailuresBecomeWarnings(t *testing.T) {
	client := &settingsClient{fakeClient: &fakeClient{}, protectErr: &gh.ErrorResponse{
		Response: &http.Response{StatusCode: http.StatusForbidden},
		Message:  "Upgrade to GitHub Pro or make this repository public to enable this feature.",
	}}

	warnings := applySettings(context.Background(), client, extrasRequest())

	want := []string{"branch acme/demo-x1 trunk", "topics java,payments", "protect trunk"}
	if !reflect.DeepEqual(client.calls, want) {
		t.Fatalf("calls = %v", client.calls)
	}
	if !client.protects[0] {
		t.Error("code owner reviews are required when there are code owners")
	}
	if len(warnings) != 1 || !strings.Contains(warnings[0], "paid plan") {
		t.Fatalf("warnings = %v", warnings)
	}
}

func TestNoExtrasMeansNoSettingsCalls(t *testing.T) {
	client := &settingsClient{fakeClient: &fakeClient{}}
	req := request("x2", 100, "acme", model.OwnerTypeOrganization)

	if w := applySettings(context.Background(), client, req); w != nil || len(client.calls) != 0 {
		t.Fatalf("warnings=%v calls=%v", w, client.calls)
	}
	if req.Branch() != "main" {
		t.Fatalf("branch = %s", req.Branch())
	}
}

type branchPusher struct{ branch string }

func (p *branchPusher) PushProject(_ context.Context, _ *generator.Project, _ string, _ git.TokenSource, _ bool, branch string) error {
	p.branch = branch
	return nil
}

func TestTheScaffoldIsPushedToTheChosenBranch(t *testing.T) {
	pusher := &branchPusher{}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: {repoID: 5}}},
		Pusher:  pusher,
	})

	resp := w.executeProvision(context.Background(), extrasRequest())

	if resp.Status != statusCompleted || pusher.branch != "trunk" {
		t.Fatalf("resp=%+v branch=%q", resp, pusher.branch)
	}
	if len(resp.Warnings) != 1 || !strings.Contains(resp.Warnings[0], "license") {
		t.Fatalf("a client without settings support reports the license: %v", resp.Warnings)
	}
}
