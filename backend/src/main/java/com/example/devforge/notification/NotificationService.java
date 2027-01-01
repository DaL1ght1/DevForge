package com.example.devforge.notification;

import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.GithubIntegrationException;
import com.example.devforge.notification.NotificationDtos.NotificationFeed;
import com.example.devforge.notification.NotificationDtos.NotificationResponse;
import com.example.devforge.notification.NotificationDtos.SlackSettingsRequest;
import com.example.devforge.notification.NotificationDtos.SlackSettingsResponse;
import com.example.devforge.notification.NotificationDtos.SlackTestResponse;
import com.example.devforge.security.TokenCipher;
import com.example.devforge.service.WorkspaceService;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

  static final Duration RETENTION = Duration.ofDays(90);

  private final NotificationRepository notifications;
  private final WorkspaceNotificationSettingsRepository settings;
  private final WorkspaceService workspaces;
  private final TokenCipher cipher;
  private final SlackClient slack;

  @Transactional(readOnly = true)
  public NotificationFeed feed(UUID keycloakId) {
    return new NotificationFeed(
        notifications.findTop30ByUserKeycloakIdOrderByCreatedAtDescIdDesc(keycloakId).stream()
            .map(NotificationResponse::of)
            .toList(),
        notifications.countByUserKeycloakIdAndReadAtIsNull(keycloakId));
  }

  @Transactional
  public void markRead(UUID keycloakId, UUID id) {
    notifications.markRead(id, keycloakId, Instant.now());
  }

  @Transactional
  public void markAllRead(UUID keycloakId) {
    notifications.markAllRead(keycloakId, Instant.now());
  }

  @Transactional(readOnly = true)
  public SlackSettingsResponse slackSettings(UUID keycloakId, UUID workspaceId) {
    workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.ADMIN);
    return settings
        .findById(workspaceId)
        .map(s -> new SlackSettingsResponse(s.getSlackWebhookEnc() != null, s.eventSet()))
        .orElse(new SlackSettingsResponse(false, EnumSet.allOf(NotificationType.class)));
  }

  @Transactional
  public SlackSettingsResponse updateSlack(
      UUID keycloakId, UUID workspaceId, SlackSettingsRequest request) {
    workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.ADMIN);
    WorkspaceNotificationSettings current =
        settings
            .findById(workspaceId)
            .orElseGet(
                () -> WorkspaceNotificationSettings.builder().workspaceId(workspaceId).build());
    String webhook = request.slackWebhook() == null ? null : request.slackWebhook().trim();
    if (webhook != null) {
      if (webhook.isEmpty()) {
        current.setSlackWebhookEnc(null);
      } else if (!SlackClient.isWebhook(webhook)) {
        throw new IllegalArgumentException(
            "Use a Slack incoming webhook URL starting with https://hooks.slack.com/services/");
      } else {
        current.setSlackWebhookEnc(encrypt(webhook));
      }
    }
    current.setEventSet(request.events());
    WorkspaceNotificationSettings saved = settings.save(current);
    return new SlackSettingsResponse(saved.getSlackWebhookEnc() != null, saved.eventSet());
  }

  public SlackTestResponse testSlack(UUID keycloakId, UUID workspaceId) {
    workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.ADMIN);
    String encrypted =
        settings
            .findById(workspaceId)
            .map(WorkspaceNotificationSettings::getSlackWebhookEnc)
            .orElseThrow(() -> new ConflictException("Add a Slack webhook first"));
    return new SlackTestResponse(
        slack.send(
            cipher.decrypt(encrypted),
            ":wave: DevForge is connected. Service and template updates will appear here."));
  }

  @Scheduled(cron = "0 17 3 * * *")
  @Transactional
  public void deleteOld() {
    int removed = notifications.deleteOlderThan(Instant.now().minus(RETENTION));
    if (removed > 0) log.info("Deleted {} notifications older than {}", removed, RETENTION);
  }

  private String encrypt(String webhook) {
    try {
      return cipher.encrypt(webhook);
    } catch (GithubIntegrationException e) {
      throw new ConflictException(
          "Slack webhooks are stored encrypted: set GITHUB_TOKEN_ENCRYPTION_KEY first");
    }
  }
}
