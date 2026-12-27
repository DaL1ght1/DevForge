package com.example.devforge.template;

import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVersionStatus;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceMember;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.AppTemplateNotFoundException;
import com.example.devforge.exception.InvalidTemplateSelectionException;
import com.example.devforge.exception.UnauthorizedAccessException;
import com.example.devforge.repository.WorkspaceMemberRepository;
import com.example.devforge.service.WorkspaceService;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Who may see, use and manage a template. Built-in and approved templates are shared; any other
 * template belongs to one workspace and is invisible outside it.
 */
@Component
@RequiredArgsConstructor
public class TemplateAccess {

  private final WorkspaceMemberRepository members;
  private final WorkspaceService workspaces;

  public void requireReadable(AppTemplate template, UUID keycloakId) {
    if (template.isShared()) return;
    if (members
        .findByWorkspaceIdAndUserKeycloakId(template.getWorkspace().getId(), keycloakId)
        .isEmpty()) {
      throw new AppTemplateNotFoundException("Template not found with id: " + template.getId());
    }
  }

  public boolean canManage(AppTemplate template, UUID keycloakId) {
    if (template.getWorkspace() == null) return false;
    return members
        .findByWorkspaceIdAndUserKeycloakId(template.getWorkspace().getId(), keycloakId)
        .map(member -> member.getRole().atLeast(WorkspaceRole.ADMIN))
        .orElse(false);
  }

  public WorkspaceMember requireManager(AppTemplate template, UUID keycloakId) {
    if (template.getWorkspace() == null) {
      throw new UnauthorizedAccessException(
          "Built-in templates are managed in the DevForge repository");
    }
    requireReadable(template, keycloakId);
    return workspaces.requireRole(template.getWorkspace().getId(), keycloakId, WorkspaceRole.ADMIN);
  }

  /** Drafts can be previewed by the admins who are about to publish them. */
  public void requirePreviewable(TemplateVersion version, UUID keycloakId) {
    requireReadable(version.getTemplate(), keycloakId);
    if (version.getStatus() != TemplateVersionStatus.PUBLISHED) {
      requireManager(version.getTemplate(), keycloakId);
    }
  }

  public void requireUsableIn(TemplateVersion version, Workspace workspace) {
    AppTemplate template = version.getTemplate();
    if (!template.isShared() && !template.getWorkspace().getId().equals(workspace.getId())) {
      throw new AppTemplateNotFoundException("Template not found with id: " + template.getId());
    }
    if (version.getStatus() != TemplateVersionStatus.PUBLISHED) {
      throw new InvalidTemplateSelectionException(
          "Version "
              + version.getVersion()
              + " of "
              + template.getName()
              + " is "
              + version.getStatus().name().toLowerCase(Locale.ROOT)
              + "; pick a published version");
    }
  }
}
