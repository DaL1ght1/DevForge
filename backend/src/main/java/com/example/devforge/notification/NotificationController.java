package com.example.devforge.notification;

import com.example.devforge.notification.NotificationDtos.NotificationFeed;
import com.example.devforge.notification.NotificationDtos.SlackSettingsRequest;
import com.example.devforge.notification.NotificationDtos.SlackSettingsResponse;
import com.example.devforge.notification.NotificationDtos.SlackTestResponse;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class NotificationController {

  private final NotificationService notifications;

  @GetMapping("/notifications")
  public NotificationFeed feed(@AuthenticationPrincipal Jwt jwt) {
    return notifications.feed(keycloakId(jwt));
  }

  @PostMapping("/notifications/{id}/read")
  public ResponseEntity<Void> markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    notifications.markRead(keycloakId(jwt), id);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/notifications/read-all")
  public ResponseEntity<Void> markAllRead(@AuthenticationPrincipal Jwt jwt) {
    notifications.markAllRead(keycloakId(jwt));
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/workspaces/{workspaceId}/notifications")
  public SlackSettingsResponse slackSettings(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID workspaceId) {
    return notifications.slackSettings(keycloakId(jwt), workspaceId);
  }

  @PutMapping("/workspaces/{workspaceId}/notifications")
  public SlackSettingsResponse updateSlack(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID workspaceId,
      @Valid @RequestBody SlackSettingsRequest request) {
    return notifications.updateSlack(keycloakId(jwt), workspaceId, request);
  }

  @PostMapping("/workspaces/{workspaceId}/notifications/test")
  public SlackTestResponse testSlack(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID workspaceId) {
    return notifications.testSlack(keycloakId(jwt), workspaceId);
  }

  private static UUID keycloakId(Jwt jwt) {
    return UUID.fromString(Objects.requireNonNull(jwt.getSubject()));
  }
}
