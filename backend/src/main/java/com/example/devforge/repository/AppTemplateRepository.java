package com.example.devforge.repository;

import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.TemplateVisibility;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface AppTemplateRepository
    extends JpaRepository<AppTemplate, UUID>, JpaSpecificationExecutor<AppTemplate> {

  Optional<AppTemplate> findByStableKeyAndWorkspaceIsNull(String stableKey);

  Optional<AppTemplate> findByWorkspaceIdAndStableKey(UUID workspaceId, String stableKey);

  boolean existsByWorkspaceIdAndNameAndStableKeyNot(
      UUID workspaceId, String name, String stableKey);

  @EntityGraph(attributePaths = {"workspace"})
  Page<AppTemplate> findAllByVisibility(TemplateVisibility visibility, Pageable pageable);
}
