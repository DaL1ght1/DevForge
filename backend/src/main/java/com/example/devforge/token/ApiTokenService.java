package com.example.devforge.token;

import com.example.devforge.audit.AuditAction;
import com.example.devforge.audit.AuditLog;
import com.example.devforge.audit.AuditResource;
import com.example.devforge.entity.User;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.ResourceNotFoundException;
import com.example.devforge.exception.UserNotFoundException;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.service.WorkspaceService;
import com.example.devforge.token.ApiTokenDtos.CreateTokenRequest;
import com.example.devforge.token.ApiTokenDtos.CreatedTokenResponse;
import com.example.devforge.token.ApiTokenDtos.TokenResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ApiTokenService {

  static final int MAX_ACTIVE = 20;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final ApiTokenRepository tokens;
  private final UserRepository users;
  private final WorkspaceService workspaces;
  private final AuditLog audit;

  @Transactional(readOnly = true)
  public List<TokenResponse> list(UUID keycloakId) {
    return tokens.findAllOwnedBy(keycloakId).stream().map(TokenResponse::of).toList();
  }

  @Transactional
  public CreatedTokenResponse create(UUID keycloakId, CreateTokenRequest request) {
    User user =
        users
            .findByKeycloakId(keycloakId)
            .orElseThrow(() -> new UserNotFoundException("User not found"));
    var member = workspaces.requireRole(request.workspaceId(), keycloakId, WorkspaceRole.MEMBER);
    Instant now = Instant.now();
    if (tokens.countActive(keycloakId, now) >= MAX_ACTIVE) {
      throw new ConflictException(
          "You already have " + MAX_ACTIVE + " active tokens. Revoke one you no longer use.");
    }
    String secret = newSecret();
    ApiToken token =
        tokens.save(
            ApiToken.builder()
                .user(user)
                .workspace(member.getWorkspace())
                .name(request.name().trim())
                .tokenPrefix(secret.substring(0, 12))
                .tokenHash(ApiTokenDecoder.hash(secret))
                .scopes(ApiToken.joinScopes(request.scopes()))
                .expiresAt(
                    request.expiresInDays() == null
                        ? null
                        : now.plus(Duration.ofDays(request.expiresInDays())))
                .build());
    audit.record(
        member.getWorkspace(),
        user,
        AuditAction.TOKEN_CREATED,
        new AuditLog.Target(AuditResource.TOKEN, token.getId(), token.getName()),
        Map.of("scopes", token.getScopes()));
    return new CreatedTokenResponse(TokenResponse.of(token), secret);
  }

  @Transactional
  public void revoke(UUID keycloakId, UUID id) {
    ApiToken token =
        tokens
            .findById(id)
            .filter(t -> t.getUser().getKeycloakId().equals(keycloakId))
            .orElseThrow(() -> new ResourceNotFoundException("Token not found"));
    if (token.getRevokedAt() != null) return;
    token.setRevokedAt(Instant.now());
    audit.record(
        token.getWorkspace(),
        token.getUser(),
        AuditAction.TOKEN_REVOKED,
        new AuditLog.Target(AuditResource.TOKEN, token.getId(), token.getName()));
  }

  static String newSecret() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return ApiTokenDecoder.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }
}
