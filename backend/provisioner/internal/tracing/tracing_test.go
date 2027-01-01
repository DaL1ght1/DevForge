package tracing

import (
	"context"
	"errors"
	"net/http"
	"strings"
	"testing"

	"github.com/segmentio/kafka-go"
	"go.opentelemetry.io/otel/codes"
	sdktrace "go.opentelemetry.io/otel/sdk/trace"
	"go.opentelemetry.io/otel/sdk/trace/tracetest"
)

const (
	traceID = "4bf92f3577b34da6a3ce929d0e0e4736"
	parent  = "00-" + traceID + "-00f067aa0ba902b7-01"
)

func record(t *testing.T) *tracetest.SpanRecorder {
	t.Helper()
	recorder := tracetest.NewSpanRecorder()
	provider := sdktrace.NewTracerProvider(sdktrace.WithSpanProcessor(recorder))
	previous := tracer
	tracer = provider.Tracer("test")
	t.Cleanup(func() { tracer = previous })
	return recorder
}

func TestJobsContinueTheTraceFromTheMessage(t *testing.T) {
	recorder := record(t)
	ctx, span := StartJob(context.Background(), []kafka.Header{{Key: "traceparent", Value: []byte(parent)}}, "PROVISION")

	_, step := Start(ctx, "push files")
	End(step, errors.New("remote rejected"))

	out := Headers(ctx)
	if len(out) != 1 || out[0].Key != "traceparent" {
		t.Fatalf("expected one traceparent header, got %v", out)
	}
	value := string(out[0].Value)
	if !strings.HasPrefix(value, "00-"+traceID+"-") || value == parent {
		t.Fatalf("outgoing header %q should be a child in trace %s", value, traceID)
	}
	req, _ := http.NewRequest(http.MethodGet, "http://backend", nil)
	InjectHTTP(ctx, req.Header)
	if req.Header.Get("traceparent") != value {
		t.Fatalf("HTTP header %q, want %q", req.Header.Get("traceparent"), value)
	}
	span.End()

	spans := recorder.Ended()
	if len(spans) != 2 {
		t.Fatalf("expected 2 spans, got %d", len(spans))
	}
	pushed, job := spans[0], spans[1]
	if job.Name() != "provision job provision" || job.Parent().SpanID().String() != "00f067aa0ba902b7" {
		t.Fatalf("job span %q has parent %s", job.Name(), job.Parent().SpanID())
	}
	if pushed.Parent().SpanID() != job.SpanContext().SpanID() {
		t.Fatal("the step should be a child of the job span")
	}
	if pushed.Status().Code != codes.Error {
		t.Fatal("a failed step should be marked as an error")
	}
}

func TestJobsWithoutATraceStartANewOne(t *testing.T) {
	recorder := record(t)
	_, span := StartJob(context.Background(), nil, "")
	span.End()
	spans := recorder.Ended()
	if len(spans) != 1 || spans[0].Parent().IsValid() {
		t.Fatal("expected one root span")
	}
}

func TestSetupWithoutAnEndpointExportsNothing(t *testing.T) {
	t.Setenv("OTEL_EXPORTER_OTLP_ENDPOINT", "")
	t.Setenv("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT", "")
	shutdown, err := Setup(context.Background(), "test")
	if err != nil {
		t.Fatal(err)
	}
	if err := shutdown(context.Background()); err != nil {
		t.Fatal(err)
	}
}

func TestSamplingRatio(t *testing.T) {
	for value, want := range map[string]float64{"": defaultRatio, "0.5": 0.5, "2": defaultRatio, "x": defaultRatio} {
		t.Setenv("OTEL_TRACES_SAMPLER_ARG", value)
		if got := ratio(); got != want {
			t.Errorf("ratio(%q) = %v, want %v", value, got, want)
		}
	}
}
