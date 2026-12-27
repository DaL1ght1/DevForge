package com.example.devforge.audit;

import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records an action in the caller's transaction: the event commits or rolls back with the change it
 * describes, so the log never shows something that did not happen.
 */
@Component
@RequiredArgsConstructor
public class AuditLog {

  private final AuditEventRepository events;
  private final JsonMapper json;

  public record Target(AuditResource type, UUID id, String name) {}

  @Transactional(propagation = Propagation.MANDATORY)
  public void record(Workspace workspace, User actor, AuditAction action, Target target) {
    record(workspace, actor, action, target, Map.of());
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void record(
      Workspace workspace, User actor, AuditAction action, Target target, Map<String, ?> details) {
    events.save(
        AuditEvent.builder()
            .workspace(workspace)
            .actor(actor)
            .actorName(actor == null ? null : actor.getUsername())
            .action(action)
            .resourceType(target.type())
            .resourceId(target.id())
            .resourceName(truncate(target.name()))
            .details(details == null || details.isEmpty() ? null : json.writeValueAsString(details))
            .build());
  }

  private static String truncate(String value) {
    if (value == null) return null;
    return value.length() > 200 ? value.substring(0, 200) : value;
  }
}
