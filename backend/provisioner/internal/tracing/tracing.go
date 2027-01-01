// Package tracing wires OpenTelemetry: spans for each provisioning job, continued from the Kafka
// message that carried it, and passed on to the response, progress events and backend calls.
package tracing

import (
	"context"
	"net/http"
	"os"
	"strconv"
	"strings"

	"github.com/segmentio/kafka-go"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/codes"
	"go.opentelemetry.io/otel/exporters/otlp/otlptrace/otlptracehttp"
	"go.opentelemetry.io/otel/propagation"
	"go.opentelemetry.io/otel/sdk/resource"
	sdktrace "go.opentelemetry.io/otel/sdk/trace"
	semconv "go.opentelemetry.io/otel/semconv/v1.37.0"
	"go.opentelemetry.io/otel/trace"
)

const defaultRatio = 0.1

var (
	propagator = propagation.TraceContext{}
	tracer     = otel.Tracer("devforge/provisioner")
)

// Setup exports spans over OTLP/HTTP when OTEL_EXPORTER_OTLP_ENDPOINT (or the traces-only variant)
// is set. Without it, trace context is still passed along, so traces that started in the backend
// stay connected, but this process records nothing.
func Setup(ctx context.Context, serviceName string) (func(context.Context) error, error) {
	otel.SetTextMapPropagator(propagator)
	if os.Getenv("OTEL_EXPORTER_OTLP_ENDPOINT") == "" && os.Getenv("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT") == "" {
		return func(context.Context) error { return nil }, nil
	}
	exporter, err := otlptracehttp.New(ctx)
	if err != nil {
		return nil, err
	}
	if name := os.Getenv("OTEL_SERVICE_NAME"); name != "" {
		serviceName = name
	}
	res, err := resource.Merge(resource.Default(), resource.NewSchemaless(semconv.ServiceName(serviceName)))
	if err != nil {
		return nil, err
	}
	provider := sdktrace.NewTracerProvider(
		sdktrace.WithBatcher(exporter),
		sdktrace.WithResource(res),
		sdktrace.WithSampler(sdktrace.ParentBased(sdktrace.TraceIDRatioBased(ratio()))),
	)
	otel.SetTracerProvider(provider)
	tracer = provider.Tracer("devforge/provisioner")
	return provider.Shutdown, nil
}

func ratio() float64 {
	if v, err := strconv.ParseFloat(strings.TrimSpace(os.Getenv("OTEL_TRACES_SAMPLER_ARG")), 64); err == nil && v >= 0 && v <= 1 {
		return v
	}
	return defaultRatio
}

type headers struct{ list *[]kafka.Header }

func (h headers) Get(key string) string {
	for _, header := range *h.list {
		if strings.EqualFold(header.Key, key) {
			return string(header.Value)
		}
	}
	return ""
}

func (h headers) Set(key, value string) {
	for i, header := range *h.list {
		if strings.EqualFold(header.Key, key) {
			(*h.list)[i].Value = []byte(value)
			return
		}
	}
	*h.list = append(*h.list, kafka.Header{Key: key, Value: []byte(value)})
}

func (h headers) Keys() []string {
	keys := make([]string, 0, len(*h.list))
	for _, header := range *h.list {
		keys = append(keys, header.Key)
	}
	return keys
}

// StartJob opens the span for one job, as a child of the trace in the message headers.
func StartJob(ctx context.Context, msgHeaders []kafka.Header, action string, attrs ...attribute.KeyValue) (context.Context, trace.Span) {
	list := append([]kafka.Header(nil), msgHeaders...)
	ctx = propagator.Extract(ctx, headers{&list})
	if action == "" {
		action = "PROVISION"
	}
	return tracer.Start(ctx, "provision job "+strings.ToLower(action),
		trace.WithSpanKind(trace.SpanKindConsumer),
		trace.WithAttributes(append(attrs, attribute.String("messaging.system", "kafka"))...))
}

// Start opens a child span for one step of a job.
func Start(ctx context.Context, name string) (context.Context, trace.Span) {
	return tracer.Start(ctx, name)
}

// End closes a span, marking it failed when err is set.
func End(span trace.Span, err error) {
	if err != nil {
		span.RecordError(err)
		span.SetStatus(codes.Error, err.Error())
	}
	span.End()
}

// Fail marks a span failed with a message, for results that are not Go errors.
func Fail(span trace.Span, message string) {
	span.SetStatus(codes.Error, message)
}

// Headers returns Kafka headers carrying the current trace, for messages sent on its behalf.
func Headers(ctx context.Context) []kafka.Header {
	var list []kafka.Header
	propagator.Inject(ctx, headers{&list})
	return list
}

// InjectHTTP adds the current trace to an outgoing HTTP request.
func InjectHTTP(ctx context.Context, h http.Header) {
	propagator.Inject(ctx, propagation.HeaderCarrier(h))
}
