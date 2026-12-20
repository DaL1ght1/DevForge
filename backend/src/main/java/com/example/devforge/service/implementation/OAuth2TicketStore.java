package com.example.devforge.service.implementation;

import com.example.devforge.dto.AuthResponse;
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
public class OAuth2TicketStore {

  private static final Duration TICKET_TTL = Duration.ofSeconds(60);
  private static final Duration STATE_TTL = Duration.ofMinutes(10);
  private static final Duration SIGNUP_TTL = Duration.ofMinutes(15);

  private static final String TICKET = "oauth:ticket:";
  private static final String STATE = "oauth:state:";
  private static final String SIGNUP = "oauth:signup:";

  private final EphemeralStore store;
  private final JsonMapper jsonMapper;
  private final SecureRandom random = new SecureRandom();

  public record PendingSignup(
      UUID keycloakId,
      String email,
      String username,
      String firstName,
      String lastName,
      AuthResponse tokens) {}

  public record PendingAuth(String state, String codeVerifier) {}

  public String storeTicket(AuthResponse response) {
    String ticket = UUID.randomUUID().toString();
    store.put(TICKET + ticket, jsonMapper.writeValueAsString(response), TICKET_TTL);
    return ticket;
  }

  public Optional<AuthResponse> consumeTicket(String ticket) {
    if (ticket == null || ticket.isBlank()) return Optional.empty();
    return store.take(TICKET + ticket).map(json -> jsonMapper.readValue(json, AuthResponse.class));
  }

  public PendingAuth createState() {
    String state = UUID.randomUUID().toString();
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    store.put(STATE + state, verifier, STATE_TTL);
    return new PendingAuth(state, verifier);
  }

  public Optional<String> consumeState(String state) {
    if (state == null || state.isBlank()) return Optional.empty();
    return store.take(STATE + state);
  }

  public String storePendingSignup(PendingSignup signup) {
    String token = UUID.randomUUID().toString();
    store.put(SIGNUP + token, jsonMapper.writeValueAsString(signup), SIGNUP_TTL);
    return token;
  }

  public Optional<PendingSignup> getPendingSignup(String token) {
    if (token == null || token.isBlank()) return Optional.empty();
    return store.get(SIGNUP + token).map(json -> jsonMapper.readValue(json, PendingSignup.class));
  }

  public void consumePendingSignup(String token) {
    if (token != null) store.remove(SIGNUP + token);
  }
}
