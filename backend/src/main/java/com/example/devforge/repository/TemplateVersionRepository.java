package com.example.devforge.repository;

import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVersionStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TemplateVersionRepository extends JpaRepository<TemplateVersion, UUID> {
  Optional<TemplateVersion> findFirstByTemplateIdAndActiveTrue(UUID templateId);

  Optional<TemplateVersion> findByTemplateIdAndContentHash(UUID templateId, String contentHash);

  Optional<TemplateVersion> findByTemplateIdAndVersion(UUID templateId, String version);

  List<TemplateVersion> findAllByTemplateIdOrderByCreatedAtDesc(UUID templateId);

  Optional<TemplateVersion> findFirstByTemplateIdAndStatusAndIdNotOrderByCreatedAtDesc(
      UUID templateId, TemplateVersionStatus status, UUID excludedId);
}
