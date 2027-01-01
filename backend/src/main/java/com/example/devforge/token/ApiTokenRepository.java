package com.example.devforge.token;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ApiTokenRepository extends JpaRepository<ApiToken, UUID> {

  @Query(
      "select t from ApiToken t join fetch t.user join fetch t.workspace where t.tokenHash = :hash")
  Optional<ApiToken> findByHash(@Param("hash") String hash);

  @Query(
      "select t from ApiToken t join fetch t.workspace where t.user.keycloakId = :keycloakId"
          + " order by t.createdAt desc")
  List<ApiToken> findAllOwnedBy(@Param("keycloakId") UUID keycloakId);

  @Query(
      "select count(t) from ApiToken t where t.user.keycloakId = :keycloakId"
          + " and t.revokedAt is null and (t.expiresAt is null or t.expiresAt > :now)")
  long countActive(@Param("keycloakId") UUID keycloakId, @Param("now") Instant now);

  @Modifying
  @Query(
      "update ApiToken t set t.lastUsedAt = :now where t.id = :id"
          + " and (t.lastUsedAt is null or t.lastUsedAt < :before)")
  int touch(@Param("id") UUID id, @Param("now") Instant now, @Param("before") Instant before);
}
