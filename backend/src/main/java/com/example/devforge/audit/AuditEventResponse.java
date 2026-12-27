package com.example.devforge.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AuditEventResponse(
    UUID id,
    AuditAction action,
    AuditResource resourceType,
    UUID resourceId,
    String resourceName,
    String actorName,
    Map<String, Object> details,
    Instant createdAt) {}
