package metrics

import (
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestGithubTransportCountsCallsAndHeadroom(t *testing.T) {
	gh := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-RateLimit-Remaining", "4321")
		if r.URL.Path == "/missing" {
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	defer gh.Close()
	client := &http.Client{Transport: GithubTransport(nil)}
	for _, path := range []string{"/ok", "/missing"} {
		res, err := client.Get(gh.URL + path)
		if err != nil {
			t.Fatal(err)
		}
		_ = res.Body.Close()
	}
	ObserveJob("COMPLETED", 3*time.Second)
	SetConsumerLag(func() float64 { return 7 })
	RenderDuration.WithLabelValues("preview").Observe(0.2)

	rec := httptest.NewRecorder()
	Handler().ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/metrics", nil))
	body, _ := io.ReadAll(rec.Body)
	for _, want := range []string{
		`devforge_github_requests_total{source="provisioner",status="2xx"} 1`,
		`devforge_github_requests_total{source="provisioner",status="4xx"} 1`,
		`devforge_github_rate_limit_remaining{source="provisioner"} 4321`,
		`devforge_worker_job_duration_seconds_count{outcome="completed"} 1`,
		`devforge_render_duration_seconds_count{kind="preview"} 1`,
		`devforge_worker_jobs_in_flight 0`,
		`devforge_worker_consumer_lag 7`,
		"go_goroutines",
	} {
		if !strings.Contains(string(body), want) {
			t.Errorf("metrics output is missing %q", want)
		}
	}
}
