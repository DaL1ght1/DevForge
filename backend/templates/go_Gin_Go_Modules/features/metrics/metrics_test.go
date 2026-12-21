package main

import (
	"net/http"
	"strings"
	"testing"
)

func TestMetricsCountRequestsByRoute(t *testing.T) {
	serve(dependencies{}, http.MethodGet, "/api/v1/ping", "")

	res := serve(dependencies{}, http.MethodGet, "/metrics", "")
	if res.Code != http.StatusOK || !strings.Contains(res.Body.String(), `route="/api/v1/ping"`) {
		t.Fatalf("status = %d, metrics do not include the ping route", res.Code)
	}
}
