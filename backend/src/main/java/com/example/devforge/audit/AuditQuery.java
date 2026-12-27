package com.example.devforge.audit;

import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.service.WorkspaceService;
import jakarta.persistence.criteria.Predicate;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class AuditQuery {

  public static final int MAX_PAGE = 100;
  static final int EXPORT_LIMIT = 50_000;
  private static final int EXPORT_BATCH = 1_000;
  private static final Sort NEWEST_FIRST =
      Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

  private final AuditEventRepository events;
  private final WorkspaceService workspaces;
  private final JsonMapper json;

  record Cursor(Instant at, UUID id) {

    String encode() {
      String raw = at.getEpochSecond() + ":" + at.getNano() + ":" + id;
      return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes());
    }

    static Cursor decode(String value) {
      if (value == null || value.isBlank()) return null;
      try {
        String[] parts =
            new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8).split(":", 3);
        return new Cursor(
            Instant.ofEpochSecond(Long.parseLong(parts[0]), Long.parseLong(parts[1])),
            UUID.fromString(parts[2]));
      } catch (RuntimeException e) {
        throw new IllegalArgumentException("Invalid cursor");
      }
    }
  }

  @Transactional(readOnly = true)
  public AuditFeed workspaceFeed(
      UUID workspaceId, UUID keycloakId, AuditFilter filter, String cursor, int size) {
    workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.MEMBER);
    return page(workspaceId, filter, Cursor.decode(cursor), size);
  }

  /** For callers that already checked access to the resource itself. */
  @Transactional(readOnly = true)
  public AuditFeed resourceFeed(UUID workspaceId, UUID resourceId, String cursor, int size) {
    return page(workspaceId, AuditFilter.forResource(resourceId), Cursor.decode(cursor), size);
  }

  public void requireExporter(UUID workspaceId, UUID keycloakId) {
    workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.ADMIN);
  }

  /** Writes up to {@link #EXPORT_LIMIT} events as CSV in batches, never holding them all. */
  public void exportCsv(UUID workspaceId, AuditFilter filter, OutputStream out) {
    try {
      out.write(
          "time,actor,action,resource_type,resource_id,resource,details\n"
              .getBytes(StandardCharsets.UTF_8));
      Cursor cursor = null;
      int written = 0;
      while (written < EXPORT_LIMIT) {
        List<AuditEvent> batch =
            fetch(workspaceId, filter, cursor, Math.min(EXPORT_BATCH, EXPORT_LIMIT - written));
        for (AuditEvent e : batch) {
          out.write(csvRow(e).getBytes(StandardCharsets.UTF_8));
        }
        written += batch.size();
        if (batch.size() < EXPORT_BATCH) break;
        AuditEvent last = batch.getLast();
        cursor = new Cursor(last.getCreatedAt(), last.getId());
        out.flush();
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private AuditFeed page(UUID workspaceId, AuditFilter filter, Cursor cursor, int size) {
    int limit = Math.clamp(size, 1, MAX_PAGE);
    List<AuditEvent> rows = fetch(workspaceId, filter, cursor, limit + 1);
    boolean more = rows.size() > limit;
    List<AuditEvent> items = more ? rows.subList(0, limit) : rows;
    String next =
        more ? new Cursor(items.getLast().getCreatedAt(), items.getLast().getId()).encode() : null;
    return new AuditFeed(items.stream().map(this::toResponse).toList(), next);
  }

  private List<AuditEvent> fetch(UUID workspaceId, AuditFilter filter, Cursor cursor, int limit) {
    return events.findBy(
        spec(workspaceId, filter, cursor), q -> q.sortBy(NEWEST_FIRST).limit(limit).all());
  }

  private static Specification<AuditEvent> spec(
      UUID workspaceId, AuditFilter filter, Cursor cursor) {
    return (root, query, cb) -> {
      List<Predicate> where = new ArrayList<>();
      where.add(cb.equal(root.get("workspace").get("id"), workspaceId));
      if (filter != null) {
        if (filter.actions() != null && !filter.actions().isEmpty())
          where.add(root.get("action").in(filter.actions()));
        if (filter.resourceType() != null)
          where.add(cb.equal(root.get("resourceType"), filter.resourceType()));
        if (filter.resourceId() != null)
          where.add(cb.equal(root.get("resourceId"), filter.resourceId()));
        if (filter.actor() != null && !filter.actor().isBlank())
          where.add(cb.equal(cb.lower(root.get("actorName")), filter.actor().toLowerCase()));
        if (filter.from() != null)
          where.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.from()));
        if (filter.to() != null) where.add(cb.lessThan(root.get("createdAt"), filter.to()));
      }
      if (cursor != null) {
        where.add(
            cb.or(
                cb.lessThan(root.get("createdAt"), cursor.at()),
                cb.and(
                    cb.equal(root.get("createdAt"), cursor.at()),
                    cb.lessThan(root.<UUID>get("id"), cursor.id()))));
      }
      return cb.and(where.toArray(Predicate[]::new));
    };
  }

  private AuditEventResponse toResponse(AuditEvent e) {
    return new AuditEventResponse(
        e.getId(),
        e.getAction(),
        e.getResourceType(),
        e.getResourceId(),
        e.getResourceName(),
        e.getActorName(),
        details(e.getDetails()),
        e.getCreatedAt());
  }

  private Map<String, Object> details(String value) {
    if (value == null || value.isBlank()) return Map.of();
    return json.readValue(value, new TypeReference<Map<String, Object>>() {});
  }

  private static String csvRow(AuditEvent e) {
    return String.join(
            ",",
            e.getCreatedAt().toString(),
            csv(e.getActorName() == null ? "DevForge" : e.getActorName()),
            e.getAction().name(),
            e.getResourceType().name(),
            e.getResourceId() == null ? "" : e.getResourceId().toString(),
            csv(e.getResourceName()),
            csv(e.getDetails()))
        + "\n";
  }

  static String csv(String value) {
    if (value == null) return "";
    String safe = value;
    if (!safe.isEmpty() && "=+-@\t\r".indexOf(safe.charAt(0)) >= 0) safe = "'" + safe;
    if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || !safe.equals(value))
      return "\"" + safe.replace("\"", "\"\"") + "\"";
    return safe;
  }
}
