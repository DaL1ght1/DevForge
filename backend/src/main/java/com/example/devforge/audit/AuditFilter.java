package com.example.devforge.audit;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record AuditFilter(
    Set<AuditAction> actions,
    AuditResource resourceType,
    UUID resourceId,
    String actor,
    Instant from,
    Instant to) {

  public static AuditFilter forResource(UUID resourceId) {
    return new AuditFilter(null, null, resourceId, null, null, null);
  }
}
