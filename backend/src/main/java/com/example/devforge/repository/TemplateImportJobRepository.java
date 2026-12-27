package com.example.devforge.repository;

import com.example.devforge.entity.TemplateImportJob;
import com.example.devforge.entity.TemplateImportStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TemplateImportJobRepository extends JpaRepository<TemplateImportJob, UUID> {

  @EntityGraph(attributePaths = {"templateVersion", "templateVersion.template"})
  Optional<TemplateImportJob> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

  @EntityGraph(attributePaths = {"workspace", "requestedBy"})
  Optional<TemplateImportJob> findWithWorkspaceById(UUID id);

  @EntityGraph(attributePaths = {"templateVersion", "templateVersion.template"})
  List<TemplateImportJob> findTop10ByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);

  boolean existsByWorkspaceIdAndStatusIn(UUID workspaceId, Collection<TemplateImportStatus> open);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Transactional
  @Query(
      "update TemplateImportJob j set j.status = :running, j.updatedAt = :now"
          + " where j.id = :id and j.status = :pending")
  int claim(
      @Param("id") UUID id,
      @Param("pending") TemplateImportStatus pending,
      @Param("running") TemplateImportStatus running,
      @Param("now") Instant now);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Transactional
  @Query(
      "update TemplateImportJob j set j.status = :failed, j.updatedAt = :now, j.message = :message"
          + " where j.status in :open and j.updatedAt < :before")
  int failStale(
      @Param("open") Collection<TemplateImportStatus> open,
      @Param("failed") TemplateImportStatus failed,
      @Param("message") String message,
      @Param("before") Instant before,
      @Param("now") Instant now);
}
