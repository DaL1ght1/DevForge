package com.example.devforge.controller;

import com.example.devforge.dto.TemplateImportJobResponse;
import com.example.devforge.dto.TemplateImportRequest;
import com.example.devforge.dto.TemplateUploadResponse;
import com.example.devforge.exception.TemplateRejectedException;
import com.example.devforge.mapper.AppTemplateMapper;
import com.example.devforge.service.TemplateImportJobService;
import com.example.devforge.service.TemplateImportService;
import com.example.devforge.service.TemplateImportService.ImportResult;
import jakarta.validation.Valid;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
@RequestMapping("/workspaces/{workspaceId}/templates")
public class WorkspaceTemplateController {

  private final TemplateImportService imports;
  private final TemplateImportJobService importJobs;
  private final AppTemplateMapper mapper;

  @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<TemplateUploadResponse> upload(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID workspaceId,
      @RequestParam("file") MultipartFile file) {
    if (file.isEmpty()) throw new TemplateRejectedException("Choose a zip file to upload");
    ImportResult result;
    try (InputStream in = file.getInputStream()) {
      result = imports.upload(workspaceId, keycloakId(jwt), in);
    } catch (IOException e) {
      throw new TemplateRejectedException("The upload could not be read");
    }
    TemplateUploadResponse body =
        new TemplateUploadResponse(
            mapper.toResponse(result.version().getTemplate()),
            mapper.toResponse(result.version()),
            result.createdTemplate(),
            result.unchanged(),
            result.warnings());
    return ResponseEntity.status(result.unchanged() ? HttpStatus.OK : HttpStatus.CREATED)
        .body(body);
  }

  @PostMapping("/import")
  public ResponseEntity<TemplateImportJobResponse> importFromGithub(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID workspaceId,
      @Valid @RequestBody TemplateImportRequest request) {
    return ResponseEntity.status(HttpStatus.ACCEPTED)
        .body(importJobs.start(workspaceId, keycloakId(jwt), request));
  }

  @GetMapping("/imports")
  public List<TemplateImportJobResponse> recentImports(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID workspaceId) {
    return importJobs.recent(workspaceId, keycloakId(jwt));
  }

  @GetMapping("/imports/{jobId}")
  public TemplateImportJobResponse importStatus(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID workspaceId, @PathVariable UUID jobId) {
    return importJobs.get(workspaceId, jobId, keycloakId(jwt));
  }

  private static UUID keycloakId(Jwt jwt) {
    return UUID.fromString(Objects.requireNonNull(jwt.getSubject()));
  }
}
