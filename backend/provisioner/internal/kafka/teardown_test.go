package kafka

import (
	"context"
	"fmt"
	"strings"
	"testing"

	"devforge/provisioner/internal/backend"
	"devforge/provisioner/internal/github"
	"devforge/provisioner/internal/model"
)

func teardownRequest(job, action string, repoID int64) model.ProvisionRequest {
	req := request(job, 100, "acme", model.OwnerTypeOrganization)
	req.Action = action
	req.RepositoryID = repoID
	return req
}

func TestArchiveTeardownArchivesByIDWithoutRendering(t *testing.T) {
	client := &fakeClient{}
	pusher := &fakePusher{}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:  pusher,
		Jobs:    &fakeJobs{claim: backend.JobClaim{Proceed: true}},
	})

	resp := w.executeProvision(context.Background(), teardownRequest("t1", model.ActionArchive, 42))

	if resp.Status != statusCompleted || resp.RepositoryID != 42 {
		t.Fatalf("unexpected response: %+v", resp)
	}
	if len(client.archived) != 1 || client.archived[0] != 42 || len(client.removed) != 0 {
		t.Fatalf("expected archive of 42, got archived=%v removed=%v", client.archived, client.removed)
	}
	if len(client.creates) != 0 || len(pusher.pushes) != 0 {
		t.Fatalf("teardown must not create or push repositories")
	}
}

func TestDeleteTeardownDeletesByID(t *testing.T) {
	client := &fakeClient{}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:  &fakePusher{},
	})

	resp := w.executeProvision(context.Background(), teardownRequest("t2", model.ActionDelete, 7))

	if resp.Status != statusCompleted || len(client.removed) != 1 || client.removed[0] != 7 {
		t.Fatalf("expected delete of 7, got %+v removed=%v", resp, client.removed)
	}
}

func TestTeardownOfMissingRepositorySucceeds(t *testing.T) {
	client := &fakeClient{teardownErr: fmt.Errorf("repo 9: %w", github.ErrRepositoryNotFound)}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:  &fakePusher{},
	})

	resp := w.executeProvision(context.Background(), teardownRequest("t3", model.ActionDelete, 9))

	if resp.Status != statusCompleted {
		t.Fatalf("missing repository should count as removed, got %+v", resp)
	}
}

func TestTeardownFailureIsReported(t *testing.T) {
	client := &fakeClient{teardownErr: fmt.Errorf("boom")}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:  &fakePusher{},
	})

	resp := w.executeProvision(context.Background(), teardownRequest("t4", model.ActionArchive, 9))

	if resp.Status != statusFailed || !strings.Contains(resp.ErrorMessage, "boom") {
		t.Fatalf("expected failure with cause, got %+v", resp)
	}
}

func TestUserRepoTeardownFallsBackToUserToken(t *testing.T) {
	installation := &fakeClient{teardownErr: fmt.Errorf("403: %w", github.ErrNotPermitted)}
	userClient := &fakeClient{}
	tokens := &fakeUserTokens{token: "user-token"}
	w := newTestWorker(t, Dependencies{
		Clients:     &fakeFactory{clients: map[int64]*fakeClient{200: installation}},
		Pusher:      &fakePusher{},
		UserTokens:  tokens,
		TokenClient: func(string) (RepoClient, error) { return userClient, nil },
	})
	req := request("t5", 200, "alice", model.OwnerTypeUser)
	req.Action = model.ActionDelete
	req.RepositoryID = 11

	resp := w.executeProvision(context.Background(), req)

	if resp.Status != statusCompleted || len(userClient.removed) != 1 || len(tokens.calls) != 1 {
		t.Fatalf("expected user-token delete, got %+v removed=%v", resp, userClient.removed)
	}
}

func TestTeardownWithoutRepositoryIDIsRejected(t *testing.T) {
	client := &fakeClient{}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:  &fakePusher{},
	})

	resp := w.executeProvision(context.Background(), teardownRequest("t6", model.ActionDelete, 0))

	if resp.Status != statusFailed || len(client.removed) != 0 {
		t.Fatalf("expected validation failure, got %+v", resp)
	}
}

func TestUnknownActionIsRejected(t *testing.T) {
	w := newTestWorker(t, Dependencies{Clients: &fakeFactory{}, Pusher: &fakePusher{}})

	resp := w.executeProvision(context.Background(), teardownRequest("t7", "EXPLODE", 1))

	if resp.Status != statusFailed || !strings.Contains(resp.ErrorMessage, "unsupported action") {
		t.Fatalf("expected unsupported action, got %+v", resp)
	}
}
