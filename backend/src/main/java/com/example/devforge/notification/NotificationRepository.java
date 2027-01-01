package com.example.devforge.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

  List<Notification> findTop30ByUserKeycloakIdOrderByCreatedAtDescIdDesc(UUID keycloakId);

  long countByUserKeycloakIdAndReadAtIsNull(UUID keycloakId);

  @Modifying
  @Query(
      "update Notification n set n.readAt = :now where n.id = :id and n.readAt is null"
          + " and n.user.id = (select u.id from User u where u.keycloakId = :keycloakId)")
  int markRead(
      @Param("id") UUID id, @Param("keycloakId") UUID keycloakId, @Param("now") Instant now);

  @Modifying
  @Query(
      "update Notification n set n.readAt = :now where n.readAt is null"
          + " and n.user.id = (select u.id from User u where u.keycloakId = :keycloakId)")
  int markAllRead(@Param("keycloakId") UUID keycloakId, @Param("now") Instant now);

  @Modifying
  @Query("delete from Notification n where n.createdAt < :before")
  int deleteOlderThan(@Param("before") Instant before);
}
