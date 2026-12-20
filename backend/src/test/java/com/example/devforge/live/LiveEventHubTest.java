package com.example.devforge.live;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class LiveEventHubTest {

  static class RecordingEmitter extends SseEmitter {
    final List<String> sent = new ArrayList<>();
    boolean broken;

    @Override
    public void send(SseEventBuilder builder) throws IOException {
      if (broken) throw new IOException("client went away");
      Set<DataWithMediaType> data = builder.build();
      StringBuilder text = new StringBuilder();
      data.forEach(d -> text.append(d.getData()));
      sent.add(text.toString());
    }
  }

  private final List<RecordingEmitter> created = new ArrayList<>();
  private final LiveEventHub hub =
      new LiveEventHub(
          () -> {
            RecordingEmitter emitter = new RecordingEmitter();
            created.add(emitter);
            return emitter;
          });

  private static LiveEvent event(UUID serviceId, UUID applicationId, String stage) {
    return new LiveEvent(UUID.randomUUID(), serviceId, applicationId, stage, Instant.now());
  }

  @Test
  void subscriberGetsSnapshotThenOnlyItsOwnEvents() {
    UUID mine = UUID.randomUUID();
    UUID other = UUID.randomUUID();
    hub.subscribe(LiveEventHub.serviceKey(mine), event(mine, null, null));
    RecordingEmitter emitter = created.getFirst();

    hub.publish(event(other, null, "RENDERING"));
    hub.publish(event(mine, null, "PUSHING"));

    assertThat(emitter.sent).hasSize(2);
    assertThat(emitter.sent.get(1)).contains("progress").contains("PUSHING");
  }

  @Test
  void applicationSubscribersSeeEventsOfTheirServices() {
    UUID app = UUID.randomUUID();
    hub.subscribe(LiveEventHub.applicationKey(app), event(null, app, null));

    hub.publish(event(UUID.randomUUID(), app, LiveEvent.UPDATED));

    assertThat(created.getFirst().sent).hasSize(2);
    assertThat(created.getFirst().sent.get(1)).contains("UPDATED");
  }

  @Test
  void brokenStreamsAreDropped() {
    UUID id = UUID.randomUUID();
    hub.subscribe(LiveEventHub.serviceKey(id), event(id, null, null));
    created.getFirst().broken = true;

    hub.publish(event(id, null, "RENDERING"));

    assertThat(hub.subscriberCount()).isZero();
  }
}
