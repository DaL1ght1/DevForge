package com.example.devforge.token;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Accepts DevForge access tokens next to Keycloak JWTs. A token becomes a JWT for its owner with no
 * realm roles, so it never carries platform admin rights, plus claims naming its scopes and
 * workspace.
 */
@RequiredArgsConstructor
public class ApiTokenDecoder implements JwtDecoder {

  public static final String PREFIX = "dfp_";
  public static final String TOKEN_CLAIM = "devforge_token";
  public static final String WORKSPACE_CLAIM = "devforge_workspace";
  static final Duration TOUCH_EVERY = Duration.ofMinutes(5);

  private final JwtDecoder keycloak;
  private final ApiTokenRepository tokens;
  private final TransactionTemplate transactions;

  @Override
  public Jwt decode(String token) {
    if (!token.startsWith(PREFIX)) return keycloak.decode(token);
    Instant now = Instant.now();
    ApiToken found =
        tokens
            .findByHash(hash(token))
            .filter(t -> t.usable(now))
            .orElseThrow(() -> new BadJwtException("Invalid or expired access token"));
    if (found.getLastUsedAt() == null || found.getLastUsedAt().isBefore(now.minus(TOUCH_EVERY))) {
      transactions.executeWithoutResult(
          _ -> tokens.touch(found.getId(), now, now.minus(TOUCH_EVERY)));
    }
    var user = found.getUser();
    var jwt =
        Jwt.withTokenValue(found.getTokenPrefix())
            .header("alg", "none")
            .subject(user.getKeycloakId().toString())
            .issuedAt(found.getCreatedAt())
            .expiresAt(found.getExpiresAt() != null ? found.getExpiresAt() : now.plusSeconds(3600))
            .claim("preferred_username", user.getUsername())
            .claim("scope", found.getScopes())
            .claim(TOKEN_CLAIM, found.getId().toString())
            .claim(WORKSPACE_CLAIM, found.getWorkspace().getId().toString());
    if (user.getEmail() != null) jwt.claim("email", user.getEmail());
    if (user.getFirstName() != null) jwt.claim("given_name", user.getFirstName());
    if (user.getLastName() != null) jwt.claim("family_name", user.getLastName());
    return jwt.build();
  }

  public static String hash(String token) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
