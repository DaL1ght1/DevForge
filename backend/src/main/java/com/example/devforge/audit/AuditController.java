package com.example.devforge.audit;

import com.example.devforge.entity.AppService;
import com.example.devforge.service.AppServiceService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequiredArgsConstructor
public class AuditController {

  private final AuditQuery audit;
  private final AppServiceService services;

  @GetMapping("/workspaces/{workspaceId}/activity")
  public AuditFeed workspaceActivity(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID workspaceId,
      @RequestParam(required = false) Set<AuditAction> action,
      @RequestParam(required = false) AuditResource resourceType,
      @RequestParam(required = false) String actor,
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "30") int size) {
    return audit.workspaceFeed(
        workspaceId,
        keycloakId(jwt),
        new AuditFilter(action, resourceType, null, actor, from, to),
        cursor,
        size);
  }

  @GetMapping(value = "/workspaces/{workspaceId}/activity/export", produces = "text/csv")
  public ResponseEntity<StreamingResponseBody> exportActivity(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID workspaceId,
      @RequestParam(required = false) Set<AuditAction> action,
      @RequestParam(required = false) AuditResource resourceType,
      @RequestParam(required = false) String actor,
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to) {
    audit.requireExporter(workspaceId, keycloakId(jwt));
    AuditFilter filter = new AuditFilter(action, resourceType, null, actor, from, to);
    String name = "devforge-activity-" + LocalDate.now(ZoneOffset.UTC) + ".csv";
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
        .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
        .body(out -> audit.exportCsv(workspaceId, filter, out));
  }

  @GetMapping("/services/{serviceId}/activity")
  public AuditFeed serviceActivity(
      @AuthenticationPrincipal Jwt jwt,
      Authentication authentication,
      @PathVariable UUID serviceId,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "30") int size) {
    AppService service = services.getService(serviceId, keycloakId(jwt), isAdmin(authentication));
    return audit.resourceFeed(service.getWorkspace().getId(), service.getId(), cursor, size);
  }

  private static UUID keycloakId(Jwt jwt) {
    return UUID.fromString(Objects.requireNonNull(jwt.getSubject()));
  }

  private static boolean isAdmin(Authentication authentication) {
    return authentication.getAuthorities().stream()
        .anyMatch(a -> Objects.equals(a.getAuthority(), "ROLE_ADMIN"));
  }
}
