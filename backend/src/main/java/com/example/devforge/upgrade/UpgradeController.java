package com.example.devforge.upgrade;

import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/services/{serviceId}/upgrade")
public class UpgradeController {

  private final ServiceUpgrades upgrades;

  @GetMapping
  public UpgradeStatus status(
      @AuthenticationPrincipal Jwt jwt, Authentication auth, @PathVariable UUID serviceId) {
    return upgrades.status(serviceId, keycloakId(jwt), isAdmin(auth));
  }

  @GetMapping("/diff")
  public UpgradeDiff diff(
      @AuthenticationPrincipal Jwt jwt, Authentication auth, @PathVariable UUID serviceId) {
    return upgrades.diff(serviceId, keycloakId(jwt), isAdmin(auth));
  }

  @PostMapping("/pull-request")
  public ServiceUpgrades.PullRequestOutcome openPullRequest(
      @AuthenticationPrincipal Jwt jwt, Authentication auth, @PathVariable UUID serviceId) {
    return upgrades.openPullRequest(serviceId, keycloakId(jwt), isAdmin(auth));
  }

  private static UUID keycloakId(Jwt jwt) {
    return UUID.fromString(Objects.requireNonNull(jwt.getSubject()));
  }

  private static boolean isAdmin(Authentication auth) {
    return auth.getAuthorities().stream()
        .anyMatch(a -> Objects.equals(a.getAuthority(), "ROLE_ADMIN"));
  }
}
