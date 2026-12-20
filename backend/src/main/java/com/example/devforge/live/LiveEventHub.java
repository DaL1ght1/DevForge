package com.example.devforge.live;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Slf4j
@Component
public class LiveEventHub {

  static final Duration STREAM_TIMEOUT = Duration.ofMinutes(10);
  static final String EVENT_NAME = "progress";

  private final Map<String, Set<SseEmitter>> subscribers = new ConcurrentHashMap<>();
  private final Supplier<SseEmitter> emitters;

  public LiveEventHub() {
    this(() -> new SseEmitter(STREAM_TIMEOUT.toMillis()));
  }

  LiveEventHub(Supplier<SseEmitter> emitters) {
    this.emitters = emitters;
  }

  public static String serviceKey(UUID id) {
    return "service:" + id;
  }

  public static String applicationKey(UUID id) {
    return "application:" + id;
  }

  public SseEmitter subscribe(String key, LiveEvent snapshot) {
    SseEmitter emitter = emitters.get();
    Set<SseEmitter> set = subscribers.computeIfAbsent(key, _ -> ConcurrentHashMap.newKeySet());
    set.add(emitter);
    Runnable remove = () -> unsubscribe(key, emitter);
    emitter.onCompletion(remove);
    emitter.onTimeout(remove);
    emitter.onError(_ -> remove.run());
    send(key, emitter, snapshot);
    return emitter;
  }

  public void publish(LiveEvent event) {
    if (event.serviceId() != null) {
      broadcast(serviceKey(event.serviceId()), event);
    }
    if (event.applicationId() != null) {
      broadcast(applicationKey(event.applicationId()), event);
    }
  }

  public int subscriberCount() {
    return subscribers.values().stream().mapToInt(Set::size).sum();
  }

  @Scheduled(fixedDelayString = "PT20S")
  void heartbeat() {
    subscribers.forEach(
        (key, emitters) -> {
          for (SseEmitter emitter : emitters) {
            try {
              emitter.send(SseEmitter.event().comment("keep-alive"));
            } catch (IOException | IllegalStateException e) {
              unsubscribe(key, emitter);
            }
          }
        });
  }

  private void broadcast(String key, LiveEvent event) {
    Set<SseEmitter> emitters = subscribers.get(key);
    if (emitters == null) return;
    for (SseEmitter emitter : emitters) {
      send(key, emitter, event);
    }
  }

  private void send(String key, SseEmitter emitter, LiveEvent event) {
    try {
      emitter.send(SseEmitter.event().name(EVENT_NAME).data(event, MediaType.APPLICATION_JSON));
    } catch (IOException | IllegalStateException e) {
      log.debug("Dropping closed event stream for {}", key);
      unsubscribe(key, emitter);
    }
  }

  private void unsubscribe(String key, SseEmitter emitter) {
    subscribers.computeIfPresent(
        key,
        (_, emitters) -> {
          emitters.remove(emitter);
          return emitters.isEmpty() ? null : emitters;
        });
  }
}
