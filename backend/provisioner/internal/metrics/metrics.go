// Package metrics holds the provisioner's Prometheus metrics, served on their own listener.
package metrics

import (
	"context"
	"errors"
	"log"
	"net/http"
	"strconv"
	"strings"
	"sync/atomic"
	"time"

	"github.com/prometheus/client_golang/prometheus"
	"github.com/prometheus/client_golang/prometheus/collectors"
	"github.com/prometheus/client_golang/prometheus/promhttp"
)

var (
	Registry = prometheus.NewRegistry()

	JobDuration = prometheus.NewHistogramVec(prometheus.HistogramOpts{
		Name:    "devforge_worker_job_duration_seconds",
		Help:    "Time the worker spends on one provisioning job, by outcome.",
		Buckets: []float64{0.5, 1, 2, 5, 10, 20, 30, 60, 120, 300, 600},
	}, []string{"outcome"})

	JobsInFlight = prometheus.NewGauge(prometheus.GaugeOpts{
		Name: "devforge_worker_jobs_in_flight",
		Help: "Provisioning jobs the worker is running now.",
	})

	RenderDuration = prometheus.NewHistogramVec(prometheus.HistogramOpts{
		Name:    "devforge_render_duration_seconds",
		Help:    "Time to render a template in memory, for previews and for provisioning.",
		Buckets: []float64{0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5, 10},
	}, []string{"kind"})

	githubRequests = prometheus.NewCounterVec(prometheus.CounterOpts{
		Name: "devforge_github_requests_total",
		Help: "GitHub API calls by status class.",
	}, []string{"source", "status"})

	githubRemaining = prometheus.NewGaugeVec(prometheus.GaugeOpts{
		Name: "devforge_github_rate_limit_remaining",
		Help: "Requests left in the current GitHub rate-limit window, as last reported.",
	}, []string{"source"})
)

func init() {
	Registry.MustRegister(
		collectors.NewGoCollector(),
		collectors.NewProcessCollector(collectors.ProcessCollectorOpts{}),
		JobDuration, JobsInFlight, RenderDuration, githubRequests, githubRemaining,
		prometheus.NewGaugeFunc(prometheus.GaugeOpts{
			Name: "devforge_worker_consumer_lag",
			Help: "Provisioning requests waiting in Kafka that the worker has not read yet.",
		}, consumerLag),
	)
	githubRemaining.WithLabelValues("provisioner").Set(-1)
}

// ObserveJob records a finished job; status is the response status (COMPLETED, FAILED, SKIPPED).
func ObserveJob(status string, elapsed time.Duration) {
	JobDuration.WithLabelValues(strings.ToLower(status)).Observe(elapsed.Seconds())
}

type githubTransport struct{ next http.RoundTripper }

// GithubTransport counts GitHub API calls and keeps the latest rate-limit headroom.
func GithubTransport(next http.RoundTripper) http.RoundTripper {
	if next == nil {
		next = http.DefaultTransport
	}
	return githubTransport{next: next}
}

func (t githubTransport) RoundTrip(req *http.Request) (*http.Response, error) {
	res, err := t.next.RoundTrip(req)
	if err != nil {
		githubRequests.WithLabelValues("provisioner", "error").Inc()
		return res, err
	}
	githubRequests.WithLabelValues("provisioner", strconv.Itoa(res.StatusCode/100)+"xx").Inc()
	if v := res.Header.Get("X-RateLimit-Remaining"); v != "" {
		if n, err := strconv.ParseFloat(strings.TrimSpace(v), 64); err == nil {
			githubRemaining.WithLabelValues("provisioner").Set(n)
		}
	}
	return res, nil
}

// Handler serves the registry in the Prometheus text format.
func Handler() http.Handler {
	return promhttp.HandlerFor(Registry, promhttp.HandlerOpts{Registry: Registry})
}

// Serve listens on addr until ctx ends. An empty addr turns metrics off.
func Serve(ctx context.Context, addr string) {
	if addr == "" {
		return
	}
	mux := http.NewServeMux()
	mux.Handle("GET /metrics", Handler())
	srv := &http.Server{Addr: addr, Handler: mux, ReadHeaderTimeout: 5 * time.Second}
	go func() {
		<-ctx.Done()
		shutdown, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_ = srv.Shutdown(shutdown)
	}()
	go func() {
		log.Printf("[Metrics] Serving Prometheus metrics on %s/metrics", addr)
		if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			log.Printf("[Metrics] Server stopped: %v", err)
		}
	}()
}

var lagSource atomic.Pointer[func() float64]

// SetConsumerLag installs the function that reports how many request messages wait unread.
func SetConsumerLag(fn func() float64) {
	lagSource.Store(&fn)
}

func consumerLag() float64 {
	if fn := lagSource.Load(); fn != nil {
		return (*fn)()
	}
	return 0
}
