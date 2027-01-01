package com.example.devforge.token;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public final class ApiTokenDtos {

  private ApiTokenDtos() {}

  /** expiresInDays: null means the token never expires. */
  public record CreateTokenRequest(
      @NotBlank @Size(max = 80) String name,
      @NotNull UUID workspaceId,
      @NotEmpty Set<TokenScope> scopes,
      @Min(1) @Max(365) Integer expiresInDays) {}

  public record TokenResponse(
      UUID id,
      String name,
      String prefix,
      UUID workspaceId,
      String workspaceName,
      Set<TokenScope> scopes,
      Instant createdAt,
      Instant expiresAt,
      Instant lastUsedAt,
      Instant revokedAt) {

    static TokenResponse of(ApiToken t) {
      return new TokenResponse(
          t.getId(),
          t.getName(),
          t.getTokenPrefix(),
          t.getWorkspace().getId(),
          t.getWorkspace().getName(),
          t.scopeSet(),
          t.getCreatedAt(),
          t.getExpiresAt(),
          t.getLastUsedAt(),
          t.getRevokedAt());
    }
  }

  /** The secret is in this response only; the server keeps a hash. */
  public record CreatedTokenResponse(TokenResponse token, String secret) {}
}
