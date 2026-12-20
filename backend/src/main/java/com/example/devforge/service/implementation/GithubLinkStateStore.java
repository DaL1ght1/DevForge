package com.example.devforge.service.implementation;

import com.example.devforge.ephemeral.EphemeralStore;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@RequiredArgsConstructor
public class GithubLinkStateStore {

  private static final Duration STATE_TTL = Duration.ofMinutes(15);
  private static final String PREFIX = "github:link:";

  private final EphemeralStore store;
  private final JsonMapper jsonMapper;
  private final SecureRandom random = new SecureRandom();

  public record PendingLink(UUID keycloakId, UUID workspaceId) {}

  public String create(UUID keycloakId, UUID workspaceId) {
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    store.put(
        PREFIX + state,
        jsonMapper.writeValueAsString(new PendingLink(keycloakId, workspaceId)),
        STATE_TTL);
    return state;
  }

  public Optional<PendingLink> consume(String state) {
    if (state == null || state.isBlank()) return Optional.empty();
    return store.take(PREFIX + state).map(json -> jsonMapper.readValue(json, PendingLink.class));
  }
}
