package com.example.devforge.observability;

import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Carries a W3C trace context across the outbox, where the Kafka send happens later on another
 * thread: capture it while the request is traced, restore it around the send.
 */
public final class TraceContext {

  static final String HEADER = "traceparent";
  private static final Pattern VALID =
      Pattern.compile("^[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");

  private static final TextMapGetter<Map<String, String>> GETTER =
      new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(Map<String, String> carrier) {
          return carrier.keySet();
        }

        @Override
        public @Nullable String get(@Nullable Map<String, String> carrier, String key) {
          return carrier == null ? null : carrier.get(key);
        }
      };

  private TraceContext() {}

  /** The current traceparent, or null when nothing is being traced. */
  public static @Nullable String capture() {
    Map<String, String> carrier = new HashMap<>();
    W3CTraceContextPropagator.getInstance().inject(Context.current(), carrier, Map::put);
    String value = carrier.get(HEADER);
    return value != null && VALID.matcher(value).matches() ? value : null;
  }

  /** Runs body as a child of the captured context, or as it is when there is none. */
  public static <T> T within(@Nullable String traceparent, Supplier<T> body) {
    if (traceparent == null || !VALID.matcher(traceparent).matches()) return body.get();
    Context parent =
        W3CTraceContextPropagator.getInstance()
            .extract(Context.root(), Map.of(HEADER, traceparent), GETTER);
    try (Scope ignored = parent.makeCurrent()) {
      return body.get();
    }
  }

  public static void within(@Nullable String traceparent, Runnable body) {
    within(
        traceparent,
        () -> {
          body.run();
          return List.of();
        });
  }
}
