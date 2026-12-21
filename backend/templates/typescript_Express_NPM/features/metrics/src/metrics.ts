import type { NextFunction, Request, Response } from "express";
import { Counter, Histogram, collectDefaultMetrics, register } from "prom-client";

collectDefaultMetrics();

const requests = new Counter({
  name: "http_requests_total",
  help: "HTTP requests by route, method and status.",
  labelNames: ["route", "method", "status"] as const,
});

const duration = new Histogram({
  name: "http_request_duration_seconds",
  help: "HTTP request latency by route and method.",
  labelNames: ["route", "method"] as const,
});

export function metricsMiddleware(req: Request, res: Response, next: NextFunction): void {
  const stop = duration.startTimer();
  res.on("finish", () => {
    const path = (req.route as { path?: string } | undefined)?.path;
    const route = path ? `${req.baseUrl}${path}` : "unmatched";
    requests.inc({ route, method: req.method, status: String(res.statusCode) });
    stop({ route, method: req.method });
  });
  next();
}

export async function metricsHandler(_req: Request, res: Response): Promise<void> {
  res.set("Content-Type", register.contentType);
  res.send(await register.metrics());
}
