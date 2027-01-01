package com.example.devforge.token;

import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "api_token")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ApiToken {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", nullable = false, updatable = false)
  private User user;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "workspace_id", nullable = false, updatable = false)
  private Workspace workspace;

  @Column(name = "name", nullable = false, length = 80)
  private String name;

  @Column(name = "token_prefix", nullable = false, length = 16, updatable = false)
  private String tokenPrefix;

  @Column(name = "token_hash", nullable = false, length = 64, updatable = false)
  private String tokenHash;

  @Column(name = "scopes", nullable = false, length = 200)
  private String scopes;

  @Column(name = "expires_at")
  private Instant expiresAt;

  @Column(name = "last_used_at")
  private Instant lastUsedAt;

  @Column(name = "revoked_at")
  private Instant revokedAt;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  public Set<TokenScope> scopeSet() {
    return Arrays.stream(scopes.split(" "))
        .filter(s -> !s.isBlank())
        .map(TokenScope::of)
        .collect(Collectors.toCollection(() -> EnumSet.noneOf(TokenScope.class)));
  }

  public static String joinScopes(Set<TokenScope> scopes) {
    return scopes.stream().map(TokenScope::value).sorted().collect(Collectors.joining(" "));
  }

  public boolean usable(Instant now) {
    return revokedAt == null && (expiresAt == null || expiresAt.isAfter(now));
  }
}
