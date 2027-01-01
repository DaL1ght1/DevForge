package com.example.devforge.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.client.ClientHttpRequestInterceptor;

/**
 * DevForge's own meters, recorded through Micrometer's global registry (Spring Boot adds the
 * Prometheus registry to it). Without a registry, as in plain unit tests, recording is a no-op.
 */
public final class DevForgeMetrics {

  private static final AtomicLong githubRemaining = new AtomicLong(-1);
  private static final ConcurrentHashMap<String, Timer> provisioningTimers =
      new ConcurrentHashMap<>();

  static {
    Metrics.gauge(
        "devforge.github.rate.limit.remaining",
        io.micrometer.core.instrument.Tags.of("source", "backend"),
        githubRemaining,
        AtomicLong::doubleValue);
  }

  private DevForgeMetrics() {}

  /** Time from the job being queued to the provisioner's final answer. */
  public static void provisioningFinished(String kind, boolean pushed, Duration elapsed) {
    if (elapsed == null || elapsed.isNegative()) return;
    String outcome = pushed ? "pushed" : "failed";
    provisioningTimers
        .computeIfAbsent(
            kind + "/" + outcome,
            _ ->
                Timer.builder("devforge.provisioning.duration")
                    .description("Time from queueing a provisioning job to its result")
                    .tag("kind", kind)
                    .tag("outcome", outcome)
                    .publishPercentileHistogram()
                    .minimumExpectedValue(Duration.ofMillis(500))
                    .maximumExpectedValue(Duration.ofMinutes(10))
                    .register(Metrics.globalRegistry))
        .record(elapsed);
  }

  /** Like provisioningFinished, once the surrounding transaction commits (or now, without one). */
  public static void provisioningFinishedAfterCommit(
      String kind, boolean pushed, java.time.Instant queuedAt, java.time.Instant finishedAt) {
    if (queuedAt == null || finishedAt == null) return;
    Duration elapsed = Duration.between(queuedAt, finishedAt);
    if (!org.springframework.transaction.support.TransactionSynchronizationManager
        .isSynchronizationActive()) {
      provisioningFinished(kind, pushed, elapsed);
      return;
    }
    org.springframework.transaction.support.TransactionSynchronizationManager
        .registerSynchronization(
            new org.springframework.transaction.support.TransactionSynchronization() {
              @Override
              public void afterCommit() {
                provisioningFinished(kind, pushed, elapsed);
              }
            });
  }

  public static Timer.Sample startPreviewRender() {
    return Timer.start(Metrics.globalRegistry);
  }

  public static void previewRendered(Timer.Sample sample, boolean ok) {
    sample.stop(
        Timer.builder("devforge.preview.render")
            .description("Time to render a preview in the provisioner, queueing included")
            .tag("outcome", ok ? "ok" : "error")
            .publishPercentileHistogram()
            .minimumExpectedValue(Duration.ofMillis(20))
            .maximumExpectedValue(Duration.ofSeconds(30))
            .register(Metrics.globalRegistry));
  }

  /** lookup: "preview" for a new preview request, "file" for opening a file of one. */
  public static void previewCache(String lookup, boolean hit) {
    Counter.builder("devforge.preview.cache")
        .description("Preview cache lookups on this instance")
        .tag("lookup", lookup)
        .tag("result", hit ? "hit" : "miss")
        .register(Metrics.globalRegistry)
        .increment();
  }

  /** Counts GitHub API calls by status class and keeps the last rate-limit headroom seen. */
  public static ClientHttpRequestInterceptor githubInterceptor() {
    return (request, body, execution) -> {
      String status = "error";
      try {
        var response = execution.execute(request, body);
        status = (response.getStatusCode().value() / 100) + "xx";
        String remaining = response.getHeaders().getFirst("X-RateLimit-Remaining");
        if (remaining != null) {
          try {
            githubRemaining.set(Long.parseLong(remaining.trim()));
          } catch (NumberFormatException ignored) {
            githubRemaining.set(-1);
          }
        }
        return response;
      } finally {
        Counter.builder("devforge.github.requests")
            .description("GitHub API calls")
            .tag("source", "backend")
            .tag("status", status)
            .register(Metrics.globalRegistry)
            .increment();
      }
    };
  }
}
