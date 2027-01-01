package com.example.devforge.demo;

import com.example.devforge.exception.ResourceNotFoundException;
import com.example.devforge.exception.UserNotFoundException;
import com.example.devforge.repository.UserRepository;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/demo")
@RequiredArgsConstructor
public class DemoController {

  private final DemoProperties demo;
  private final DemoQuota quota;
  private final UserRepository users;

  public record DemoInfo(
      boolean enabled, String githubOrg, Integer dailyLimit, Long retentionHours) {}

  public record QuotaResponse(long used, int limit, long remaining, Instant resetsAt) {}

  @GetMapping
  public DemoInfo info() {
    if (!demo.enabled()) {
      return new DemoInfo(false, null, null, null);
    }
    return new DemoInfo(true, demo.githubOrg(), demo.dailyLimit(), demo.retention().toHours());
  }

  @GetMapping("/quota")
  public QuotaResponse quota(@AuthenticationPrincipal Jwt jwt) {
    if (!demo.enabled()) {
      throw new ResourceNotFoundException("Demo mode is off");
    }
    UUID keycloakId = UUID.fromString(jwt.getSubject());
    var user =
        users
            .findByKeycloakId(keycloakId)
            .orElseThrow(() -> new UserNotFoundException("User not found"));
    DemoQuota.Status status = quota.status(user);
    return new QuotaResponse(
        status.used(),
        status.limit(),
        Math.max(0, status.limit() - status.used()),
        status.resetsAt());
  }
}
