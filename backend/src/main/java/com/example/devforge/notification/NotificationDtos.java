package com.example.devforge.notification;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class NotificationDtos {

  private NotificationDtos() {}

  public record NotificationResponse(
      UUID id,
      NotificationType type,
      String title,
      String body,
      String link,
      boolean read,
      Instant createdAt) {

    static NotificationResponse of(Notification n) {
      return new NotificationResponse(
          n.getId(),
          n.getType(),
          n.getTitle(),
          n.getBody(),
          n.getLink(),
          n.getReadAt() != null,
          n.getCreatedAt());
    }
  }

  public record NotificationFeed(List<NotificationResponse> items, long unread) {}

  public record SlackSettingsResponse(boolean slackConfigured, Set<NotificationType> events) {}

  /** slackWebhook: null keeps the stored one, an empty string removes it. */
  public record SlackSettingsRequest(
      @Size(max = 300) String slackWebhook, @NotNull Set<NotificationType> events) {}

  public record SlackTestResponse(boolean delivered) {}
}
