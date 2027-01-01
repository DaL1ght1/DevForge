package kafka

import (
	"context"
	"errors"
	"strings"
	"sync"
	"testing"
	"time"

	"devforge/provisioner/internal/model"
	"devforge/provisioner/internal/tracing"

	kafka "github.com/segmentio/kafka-go"
)

type fakeWriter struct {
	failures int
	mu       sync.Mutex
	calls    int
	written  []kafka.Message
}

func (f *fakeWriter) WriteMessages(_ context.Context, msgs ...kafka.Message) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.calls++
	if f.failures > 0 {
		f.failures--
		return errors.New("broker unavailable")
	}
	f.written = append(f.written, msgs...)
	return nil
}

func TestTransientPushFailureIsRetriedWithForce(t *testing.T) {
	client := &fakeClient{repoID: 5}
	pusher := &fakePusher{failures: 2}
	w := newTestWorker(t, Dependencies{
		Clients:      &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:       pusher,
		RetryBackoff: time.Millisecond,
	})

	resp := w.executeProvision(context.Background(), request("r1", 100, "acme", model.OwnerTypeOrganization))

	if resp.Status != statusCompleted {
		t.Fatalf("expected success after retries, got %+v", resp)
	}
	if len(pusher.pushes) != 3 || pusher.pushes[0].force || !pusher.pushes[1].force || !pusher.pushes[2].force {
		t.Fatalf("expected 3 pushes, forced after the first: %+v", pusher.pushes)
	}
	if len(client.deletes) != 0 {
		t.Fatalf("repository must not be deleted when a retry succeeds")
	}
}

func TestPushGivesUpAfterMaxAttemptsAndCleansUp(t *testing.T) {
	client := &fakeClient{repoID: 6}
	pusher := &fakePusher{failures: pushAttempts}
	w := newTestWorker(t, Dependencies{
		Clients:      &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:       pusher,
		RetryBackoff: time.Millisecond,
	})

	resp := w.executeProvision(context.Background(), request("r2", 100, "acme", model.OwnerTypeOrganization))

	if resp.Status != statusFailed || len(pusher.pushes) != pushAttempts || len(client.deletes) != 1 {
		t.Fatalf("expected failure after %d pushes with cleanup, got %+v pushes=%d deletes=%v",
			pushAttempts, resp, len(pusher.pushes), client.deletes)
	}
}

func TestResponsePublishIsRetried(t *testing.T) {
	writer := &fakeWriter{failures: 2}
	w := newWorker(nil, writer, Dependencies{RetryBackoff: time.Millisecond})

	if err := w.publishResponse(context.Background(), model.ProvisionResponse{ServiceID: "s", Status: statusCompleted}); err != nil {
		t.Fatalf("publishResponse: %v", err)
	}
	if writer.calls != 3 || len(writer.written) != 1 {
		t.Fatalf("calls=%d written=%d, want 3 calls and 1 message", writer.calls, len(writer.written))
	}
}

func TestDeadLetterKeepsPayloadAndRecordsReason(t *testing.T) {
	dlq := &fakeWriter{}
	w := newWorker(nil, nil, Dependencies{})
	w.dlq = dlq
	msg := kafka.Message{Topic: "req", Partition: 2, Offset: 9, Key: []byte("k"), Value: []byte("{not json")}

	if err := w.deadLetter(context.Background(), msg, "malformed JSON"); err != nil {
		t.Fatalf("deadLetter: %v", err)
	}
	if len(dlq.written) != 1 {
		t.Fatalf("expected one dead-lettered message, got %d", len(dlq.written))
	}
	got := dlq.written[0]
	headers := map[string]string{}
	for _, h := range got.Headers {
		headers[h.Key] = string(h.Value)
	}
	if string(got.Value) != "{not json" || headers[errorHeader] != "malformed JSON" || headers["x-devforge-source"] != "req/2/9" {
		t.Fatalf("unexpected dead letter: value=%q headers=%v", got.Value, headers)
	}
}

func TestResponseCarriesTheJobTrace(t *testing.T) {
	writer := &fakeWriter{}
	w := newWorker(nil, writer, Dependencies{RetryBackoff: time.Millisecond})
	parent := "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
	ctx, span := tracing.StartJob(context.Background(), []kafka.Header{{Key: "traceparent", Value: []byte(parent)}}, "PROVISION")
	defer span.End()

	if err := w.publishResponse(ctx, model.ProvisionResponse{ServiceID: "s", Status: statusCompleted}); err != nil {
		t.Fatalf("publishResponse: %v", err)
	}
	var got string
	for _, h := range writer.written[0].Headers {
		if h.Key == "traceparent" {
			got = string(h.Value)
		}
	}
	if !strings.HasPrefix(got, "00-4bf92f3577b34da6a3ce929d0e0e4736-") {
		t.Fatalf("response traceparent %q is not in the job's trace", got)
	}
}

func TestDemoRequestCreatesTheDistinctRepositoryName(t *testing.T) {
	client := &fakeClient{repoID: 5}
	w := newTestWorker(t, Dependencies{
		Clients: &fakeFactory{clients: map[int64]*fakeClient{100: client}},
		Pusher:  &fakePusher{},
	})
	req := request("d1", 100, "devforge-demo", model.OwnerTypeOrganization)
	req.RepositoryName = req.ServiceName + "-1a2b3c"

	resp := w.executeProvision(context.Background(), req)

	if resp.Status != statusCompleted {
		t.Fatalf("expected success, got %+v", resp)
	}
	if len(client.creates) != 1 || client.creates[0].name != req.RepositoryName || client.creates[0].owner != "devforge-demo" {
		t.Fatalf("creates = %+v, want one %s in devforge-demo", client.creates, req.RepositoryName)
	}
}
