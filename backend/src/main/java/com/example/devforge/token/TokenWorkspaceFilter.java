package com.example.devforge.token;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Hibernate filter parameters that hide memberships outside the token's workspace. Every access
 * check and visibility query goes through WorkspaceMember, so a token can only reach its own
 * workspace (plus public templates). Sessions opened without a token see everything as before.
 */
public final class TokenWorkspaceFilter {

  public static final String NAME = "tokenWorkspace";
  static final UUID NONE = new UUID(0, 0);

  private TokenWorkspaceFilter() {}

  static UUID current() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth instanceof JwtAuthenticationToken jwt
        && jwt.getToken().getClaimAsString(ApiTokenDecoder.WORKSPACE_CLAIM) instanceof String id) {
      return UUID.fromString(id);
    }
    return null;
  }

  public static final class Unscoped implements Supplier<Boolean> {
    @Override
    public Boolean get() {
      return current() == null;
    }
  }

  public static final class Workspace implements Supplier<UUID> {
    @Override
    public UUID get() {
      UUID id = current();
      return id == null ? NONE : id;
    }
  }
}
