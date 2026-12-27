package com.example.devforge.service;

import com.example.devforge.dto.TemplateFilter;
import com.example.devforge.dto.TemplateOptionsResponse;
import com.example.devforge.dto.TemplateScope;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.TemplateFramework;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVisibility;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface AppTemplateService {

  Page<AppTemplate> listTemplates(
      UUID keycloakId, UUID workspaceId, TemplateScope scope, Pageable pageable);

  AppTemplate getTemplate(UUID id, UUID keycloakId);

  Page<AppTemplate> getTemplatesByLanguages(TemplateLanguage language, Pageable pageable);

  Page<AppTemplate> getTemplatesByFramework(TemplateFramework framework, Pageable pageable);

  Page<AppTemplate> getTemplatesByFilter(TemplateFilter templateFilter, Pageable pageable);

  TemplateOptionsResponse getOptions(UUID id, UUID keycloakId);

  List<TemplateVersion> listVersions(UUID templateId, UUID keycloakId);

  TemplateVersion publish(UUID templateId, UUID versionId, UUID keycloakId);

  TemplateVersion deprecate(UUID templateId, UUID versionId, UUID keycloakId);

  AppTemplate requestVisibility(UUID templateId, TemplateVisibility requested, UUID keycloakId);

  Page<AppTemplate> listAwaitingReview(Pageable pageable);

  AppTemplate review(UUID templateId, boolean approve, UUID keycloakId);
}
