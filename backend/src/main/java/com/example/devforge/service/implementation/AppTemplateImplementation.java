package com.example.devforge.service.implementation;

import com.example.devforge.audit.AuditAction;
import com.example.devforge.audit.AuditLog;
import com.example.devforge.audit.AuditLog.Target;
import com.example.devforge.audit.AuditResource;
import com.example.devforge.dto.TemplateFilter;
import com.example.devforge.dto.TemplateOptionsResponse;
import com.example.devforge.dto.TemplateScope;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.TemplateFramework;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVersionStatus;
import com.example.devforge.entity.TemplateVisibility;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.AppTemplateNotFoundException;
import com.example.devforge.exception.AppTemplateVersionNotFoundException;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.repository.AppTemplateRepository;
import com.example.devforge.repository.TemplateSpecs;
import com.example.devforge.repository.TemplateVersionRepository;
import com.example.devforge.service.AppTemplateService;
import com.example.devforge.service.WorkspaceService;
import com.example.devforge.template.TemplateAccess;
import com.example.devforge.template.TemplateManifest;
import com.example.devforge.template.TemplateManifestCache;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AppTemplateImplementation implements AppTemplateService {

  private final AppTemplateRepository appTemplateRepository;
  private final TemplateVersionRepository templateVersionRepository;
  private final TemplateManifestCache manifests;
  private final TemplateAccess access;
  private final WorkspaceService workspaces;
  private final AuditLog audit;
  private final com.example.devforge.repository.UserRepository users;
  private final com.example.devforge.notification.Notifier notifier;

  @Override
  @Transactional(readOnly = true)
  public Page<AppTemplate> listTemplates(
      UUID keycloakId, UUID workspaceId, TemplateScope scope, Pageable pageable) {
    TemplateScope effective = scope == null ? TemplateScope.ALL : scope;
    if (workspaceId != null) {
      workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.MEMBER);
    }
    Specification<AppTemplate> spec =
        switch (effective) {
          case PUBLIC -> TemplateSpecs.shared().and(TemplateSpecs.usable());
          case WORKSPACE -> {
            if (workspaceId == null) {
              throw new IllegalArgumentException("scope=WORKSPACE needs a workspaceId");
            }
            yield TemplateSpecs.ownedBy(workspaceId);
          }
          case ALL ->
              (workspaceId == null
                      ? TemplateSpecs.shared()
                      : TemplateSpecs.shared().or(TemplateSpecs.ownedBy(workspaceId)))
                  .and(TemplateSpecs.usable());
        };
    return appTemplateRepository.findAll(spec, sorted(pageable));
  }

  @Override
  @Transactional(readOnly = true)
  public AppTemplate getTemplate(UUID id, UUID keycloakId) {
    AppTemplate template = find(id);
    access.requireReadable(template, keycloakId);
    return template;
  }

  @Override
  public Page<AppTemplate> getTemplatesByLanguages(TemplateLanguage language, Pageable pageable) {
    return appTemplateRepository.findAll(
        catalog().and(TemplateSpecs.language(language)), sorted(pageable));
  }

  @Override
  public Page<AppTemplate> getTemplatesByFramework(TemplateFramework framework, Pageable pageable) {
    return appTemplateRepository.findAll(
        catalog().and(TemplateSpecs.from(new TemplateFilter(framework, null))), sorted(pageable));
  }

  @Override
  public Page<AppTemplate> getTemplatesByFilter(TemplateFilter templateFilter, Pageable pageable) {
    return appTemplateRepository.findAll(
        catalog().and(TemplateSpecs.from(templateFilter)), sorted(pageable));
  }

  @Override
  @Transactional(readOnly = true)
  public TemplateOptionsResponse getOptions(UUID id, UUID keycloakId) {
    TemplateVersion version =
        templateVersionRepository
            .findById(id)
            .or(() -> templateVersionRepository.findFirstByTemplateIdAndActiveTrue(id))
            .orElseThrow(() -> new AppTemplateVersionNotFoundException(id));
    access.requirePreviewable(version, keycloakId);
    TemplateManifest manifest = manifests.get(version);
    return new TemplateOptionsResponse(
        version.getTemplate().getId(),
        version.getId(),
        version.getVersion(),
        version.getContentHash(),
        manifest.schemaVersion(),
        manifest.variables(),
        manifest.features());
  }

  @Override
  @Transactional(readOnly = true)
  public List<TemplateVersion> listVersions(UUID templateId, UUID keycloakId) {
    AppTemplate template = getTemplate(templateId, keycloakId);
    List<TemplateVersion> all =
        templateVersionRepository.findAllByTemplateIdOrderByCreatedAtDesc(templateId);
    if (access.canManage(template, keycloakId)) return all;
    return all.stream().filter(v -> v.getStatus() == TemplateVersionStatus.PUBLISHED).toList();
  }

  @Override
  @Transactional
  public TemplateVersion publish(UUID templateId, UUID versionId, UUID keycloakId) {
    TemplateVersion version = managedVersion(templateId, versionId, keycloakId);
    if (version.getStatus() != TemplateVersionStatus.DRAFT) {
      throw new ConflictException("Only draft versions can be published");
    }
    templateVersionRepository
        .findFirstByTemplateIdAndActiveTrue(templateId)
        .ifPresent(
            prior -> {
              prior.setActive(false);
              templateVersionRepository.saveAndFlush(prior);
            });
    version.setStatus(TemplateVersionStatus.PUBLISHED);
    version.setActive(true);
    TemplateManifest manifest = manifests.get(version);
    AppTemplate template = version.getTemplate();
    template.setName(manifest.name());
    template.setDescription(manifest.description());
    template.setLogo(manifest.logo());
    template.setLanguage(manifest.language());
    template.setFramework(manifest.framework());
    template.setBuildTool(manifest.buildTool());
    appTemplateRepository.save(template);
    TemplateVersion saved = templateVersionRepository.save(version);
    record(template, keycloakId, AuditAction.TEMPLATE_PUBLISHED, version.getVersion());
    notifier.templateUpdated(saved);
    return saved;
  }

  @Override
  @Transactional
  public TemplateVersion deprecate(UUID templateId, UUID versionId, UUID keycloakId) {
    TemplateVersion version = managedVersion(templateId, versionId, keycloakId);
    if (version.getStatus() == TemplateVersionStatus.DEPRECATED) return version;
    boolean wasActive = version.isActive();
    version.setStatus(TemplateVersionStatus.DEPRECATED);
    version.setActive(false);
    templateVersionRepository.saveAndFlush(version);
    if (wasActive) {
      templateVersionRepository
          .findFirstByTemplateIdAndStatusAndIdNotOrderByCreatedAtDesc(
              templateId, TemplateVersionStatus.PUBLISHED, versionId)
          .ifPresent(
              next -> {
                next.setActive(true);
                templateVersionRepository.save(next);
              });
    }
    record(
        version.getTemplate(), keycloakId, AuditAction.TEMPLATE_DEPRECATED, version.getVersion());
    return version;
  }

  @Override
  @Transactional
  public AppTemplate requestVisibility(
      UUID templateId, TemplateVisibility requested, UUID keycloakId) {
    AppTemplate template = find(templateId);
    access.requireManager(template, keycloakId);
    TemplateVisibility before = template.getVisibility();
    switch (requested) {
      case PRIVATE -> template.setVisibility(TemplateVisibility.PRIVATE);
      case PUBLIC -> {
        if (template.getVisibility() == TemplateVisibility.PRIVATE) {
          template.setVisibility(TemplateVisibility.REVIEW);
        }
      }
      case REVIEW ->
          throw new IllegalArgumentException("Ask for PUBLIC; an admin then reviews the template");
    }
    if (template.getVisibility() != before) {
      record(
          template,
          keycloakId,
          template.getVisibility() == TemplateVisibility.PRIVATE
              ? AuditAction.TEMPLATE_MADE_PRIVATE
              : AuditAction.TEMPLATE_SHARING_REQUESTED,
          null);
    }
    return appTemplateRepository.save(template);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<AppTemplate> listAwaitingReview(Pageable pageable) {
    return appTemplateRepository.findAllByVisibility(TemplateVisibility.REVIEW, sorted(pageable));
  }

  @Override
  @Transactional
  public AppTemplate review(UUID templateId, boolean approve, UUID keycloakId) {
    AppTemplate template = find(templateId);
    if (template.getVisibility() != TemplateVisibility.REVIEW) {
      throw new ConflictException("This template is not waiting for review");
    }
    template.setVisibility(approve ? TemplateVisibility.PUBLIC : TemplateVisibility.PRIVATE);
    record(
        template,
        keycloakId,
        approve ? AuditAction.TEMPLATE_APPROVED : AuditAction.TEMPLATE_REJECTED,
        null);
    return appTemplateRepository.save(template);
  }

  private void record(AppTemplate template, UUID keycloakId, AuditAction action, String version) {
    if (template.getWorkspace() == null) return;
    audit.record(
        template.getWorkspace(),
        users.findByKeycloakId(keycloakId).orElse(null),
        action,
        new Target(AuditResource.TEMPLATE, template.getId(), template.getName()),
        version == null ? java.util.Map.of() : java.util.Map.of("version", version));
  }

  private TemplateVersion managedVersion(UUID templateId, UUID versionId, UUID keycloakId) {
    AppTemplate template = find(templateId);
    access.requireManager(template, keycloakId);
    return templateVersionRepository
        .findById(versionId)
        .filter(v -> v.getTemplate().getId().equals(templateId))
        .orElseThrow(() -> new AppTemplateVersionNotFoundException(versionId));
  }

  private AppTemplate find(UUID id) {
    return appTemplateRepository
        .findById(id)
        .orElseThrow(() -> new AppTemplateNotFoundException("Template not found with id: " + id));
  }

  private static Specification<AppTemplate> catalog() {
    return TemplateSpecs.shared().and(TemplateSpecs.usable());
  }

  private static Pageable sorted(Pageable pageable) {
    if (pageable.getSort().isSorted()) return pageable;
    return PageRequest.of(
        pageable.getPageNumber(), pageable.getPageSize(), Sort.by(Sort.Direction.ASC, "createdAt"));
  }
}
