package com.example.devforge.notification;

import com.example.devforge.entity.AppService;
import com.example.devforge.entity.Application;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.security.TokenCipher;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Creates notifications in the caller's transaction, so they exist only if the change they describe
 * commits. Slack messages are sent after the commit, on a background thread.
 */
@Slf4j
@Component
public class Notifier {

  static final int MAX_UPDATE_FANOUT = 5000;

  private final NotificationRepository notifications;
  private final WorkspaceNotificationSettingsRepository settings;
  private final AppServiceRepository services;
  private final TokenCipher cipher;
  private final SlackClient slack;
  private final String frontendUrl;

  public Notifier(
      NotificationRepository notifications,
      WorkspaceNotificationSettingsRepository settings,
      AppServiceRepository services,
      TokenCipher cipher,
      SlackClient slack,
      @Value("${devforge.frontend-url}") String frontendUrl) {
    this.notifications = notifications;
    this.settings = settings;
    this.services = services;
    this.cipher = cipher;
    this.slack = slack;
    this.frontendUrl = frontendUrl;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void serviceFinished(AppService service, boolean pushed) {
    finished(
        service.getWorkspace(),
        service.getOwner(),
        service.getName(),
        "/services/" + service.getId(),
        pushed,
        pushed ? service.getRepositoryUrl() : service.getFailureReason());
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void applicationFinished(Application application, boolean pushed) {
    finished(
        application.getWorkspace(),
        application.getOwner(),
        application.getName(),
        "/applications/" + application.getId(),
        pushed,
        pushed ? application.getRepositoryUrl() : application.getFailureReason());
  }

  private void finished(
      Workspace workspace, User owner, String name, String link, boolean pushed, String detail) {
    NotificationType type =
        pushed ? NotificationType.SERVICE_READY : NotificationType.PROVISIONING_FAILED;
    String title = pushed ? name + " is ready on GitHub" : name + " could not be created";
    if (owner != null) save(owner, workspace, type, title, detail, link);
    String slackText =
        (pushed ? ":white_check_mark: *" : ":x: *")
            + name
            + (pushed ? "* is ready on GitHub" : "* could not be created")
            + (detail != null ? ": " + detail : "")
            + "\n<"
            + frontendUrl
            + link
            + "|Open in DevForge>";
    slackAfterCommit(workspace, type, slackText);
  }

  /** Tells owners of services on older versions of the template that a newer one exists. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void templateUpdated(TemplateVersion latest) {
    String template = latest.getTemplate().getName();
    String title = template + " " + latest.getVersion() + " is available";
    List<AppService> outdated = services.findOutdated(latest.getTemplate().getId(), latest.getId());
    if (outdated.size() > MAX_UPDATE_FANOUT) outdated = outdated.subList(0, MAX_UPDATE_FANOUT);

    Map<UUID, List<AppService>> byOwner = new LinkedHashMap<>();
    Map<UUID, List<AppService>> byWorkspace = new LinkedHashMap<>();
    for (AppService s : outdated) {
      if (s.getOwner() != null) {
        byOwner.computeIfAbsent(s.getOwner().getId(), _ -> new ArrayList<>()).add(s);
      }
      byWorkspace.computeIfAbsent(s.getWorkspace().getId(), _ -> new ArrayList<>()).add(s);
    }
    List<Notification> rows = new ArrayList<>();
    for (List<AppService> owned : byOwner.values()) {
      AppService first = owned.getFirst();
      rows.add(
          Notification.builder()
              .user(first.getOwner())
              .workspace(owned.size() == 1 ? first.getWorkspace() : null)
              .type(NotificationType.TEMPLATE_UPDATE)
              .title(title)
              .body(
                  owned.size() == 1
                      ? first.getName() + " uses an older version"
                      : owned.size() + " of your services use an older version")
              .link(owned.size() == 1 ? "/services/" + first.getId() : "/services")
              .build());
    }
    notifications.saveAll(rows);
    for (List<AppService> inWorkspace : byWorkspace.values()) {
      slackAfterCommit(
          inWorkspace.getFirst().getWorkspace(),
          NotificationType.TEMPLATE_UPDATE,
          ":arrow_up: *"
              + title
              + "*: "
              + inWorkspace.size()
              + (inWorkspace.size() == 1 ? " service uses" : " services use")
              + " an older version\n<"
              + frontendUrl
              + "/services|Open in DevForge>");
    }
  }

  private void save(
      User user,
      Workspace workspace,
      NotificationType type,
      String title,
      String body,
      String link) {
    notifications.save(
        Notification.builder()
            .user(user)
            .workspace(workspace)
            .type(type)
            .title(truncate(title, 200))
            .body(truncate(body, 500))
            .link(link)
            .build());
  }

  private void slackAfterCommit(Workspace workspace, NotificationType type, String text) {
    if (workspace == null) return;
    WorkspaceNotificationSettings config = settings.findById(workspace.getId()).orElse(null);
    if (config == null
        || config.getSlackWebhookEnc() == null
        || !config.eventSet().contains(type)) {
      return;
    }
    String encrypted = config.getSlackWebhookEnc();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {
              slack.sendLater(cipher.decrypt(encrypted), text);
            } catch (RuntimeException e) {
              log.warn(
                  "Slack notification for workspace {} skipped: {}",
                  workspace.getId(),
                  e.getMessage());
            }
          }
        });
  }

  private static String truncate(String value, int max) {
    return value == null || value.length() <= max ? value : value.substring(0, max - 1) + "…";
  }
}
