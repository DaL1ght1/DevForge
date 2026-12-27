package com.example.devforge.service;

import com.example.devforge.dto.TemplateImportJobResponse;
import com.example.devforge.dto.TemplateImportRequest;
import java.util.List;
import java.util.UUID;

public interface TemplateImportJobService {

  TemplateImportJobResponse start(UUID workspaceId, UUID keycloakId, TemplateImportRequest request);

  TemplateImportJobResponse get(UUID workspaceId, UUID jobId, UUID keycloakId);

  List<TemplateImportJobResponse> recent(UUID workspaceId, UUID keycloakId);

  void run(UUID jobId);
}
