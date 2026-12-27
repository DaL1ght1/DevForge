package com.example.devforge.service;

import com.example.devforge.client.TemplateValidationReport.Issue;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;

public interface TemplateImportService {

  record ImportResult(
      TemplateVersion version, boolean createdTemplate, boolean unchanged, List<Issue> warnings) {}

  record Source(TemplateSourceType type, String repository, String ref, String path) {
    public static final Source UPLOAD = new Source(TemplateSourceType.UPLOAD, null, null, null);
  }

  ImportResult upload(UUID workspaceId, UUID keycloakId, InputStream archive);

  /** Unpacks, checks and stores an archive; nothing is saved unless every check passes. */
  ImportResult importArchive(Workspace workspace, User user, InputStream archive, Source source);
}
