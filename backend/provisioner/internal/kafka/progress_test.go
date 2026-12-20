package kafka

import (
	"context"
	"encoding/json"
	"testing"

	"devforge/provisioner/internal/model"
)

func TestProvisionReportsEachStageInOrder(t *testing.T) {
	client := &fakeClient{repoID: 7}
	progress := &fakeWriter{}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:  &fakePusher{},
	})
	w.progress = progress

	resp := w.executeProvision(context.Background(), request("job-1", 100, "acme", model.OwnerTypeOrganization))
	if resp.Status != "COMPLETED" {
		t.Fatalf("unexpected response %+v", resp)
	}

	want := []string{model.StageRendering, model.StageCreatingRepository, model.StagePushing}
	if len(progress.written) != len(want) {
		t.Fatalf("got %d progress events, want %d", len(progress.written), len(want))
	}
	for i, msg := range progress.written {
		var event model.ProgressEvent
		if err := json.Unmarshal(msg.Value, &event); err != nil {
			t.Fatalf("event %d is not JSON: %v", i, err)
		}
		if event.Stage != want[i] || event.JobID != "job-1" || string(msg.Key) != "job-1" {
			t.Fatalf("event %d = %+v (key %q), want stage %s for job-1", i, event, msg.Key, want[i])
		}
	}
}

func TestProgressFailureDoesNotFailTheJob(t *testing.T) {
	client := &fakeClient{repoID: 7}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:  &fakePusher{},
	})
	w.progress = &fakeWriter{failures: 10}

	resp := w.executeProvision(context.Background(), request("job-2", 100, "acme", model.OwnerTypeOrganization))
	if resp.Status != "COMPLETED" {
		t.Fatalf("progress errors must not fail provisioning, got %+v", resp)
	}
}
