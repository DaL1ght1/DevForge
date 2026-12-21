import { Counter, Histogram, collectDefaultMetrics } from "prom-client";

collectDefaultMetrics();

export const requests = new Counter({
  name: "http_requests_total",
  help: "HTTP requests by route, method and status.",
  labelNames: ["route", "method", "status"] as const,
});

export const duration = new Histogram({
  name: "http_request_duration_seconds",
  help: "HTTP request latency by route and method.",
  labelNames: ["route", "method"] as const,
});
