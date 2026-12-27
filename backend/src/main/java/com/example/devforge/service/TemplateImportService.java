package com.example.devforge.service;

import com.example.devforge.client.TemplateValidationReport.Issue;
import com.example.devforge.entity.TemplateVersion;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;

public interface TemplateImportService {

  record ImportResult(
      TemplateVersion version, boolean createdTemplate, boolean unchanged, List<Issue> warnings) {}

  ImportResult upload(UUID workspaceId, UUID keycloakId, InputStream archive);
}
