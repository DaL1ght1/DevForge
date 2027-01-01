package com.example.devforge.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "workspace_notification_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WorkspaceNotificationSettings {

  @Id
  @Column(name = "workspace_id")
  private UUID workspaceId;

  @JdbcTypeCode(SqlTypes.LONGVARCHAR)
  @Column(name = "slack_webhook_enc", columnDefinition = "TEXT")
  private String slackWebhookEnc;

  @Column(name = "events", nullable = false, length = 200)
  private String events;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  public Set<NotificationType> eventSet() {
    if (events == null || events.isBlank()) return EnumSet.noneOf(NotificationType.class);
    return Arrays.stream(events.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .map(NotificationType::valueOf)
        .collect(Collectors.toCollection(() -> EnumSet.noneOf(NotificationType.class)));
  }

  public void setEventSet(Set<NotificationType> set) {
    events = set.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
  }
}
