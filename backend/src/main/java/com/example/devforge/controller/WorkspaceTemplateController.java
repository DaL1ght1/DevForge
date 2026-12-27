package com.example.devforge.controller;

import com.example.devforge.dto.TemplateUploadResponse;
import com.example.devforge.exception.TemplateRejectedException;
import com.example.devforge.mapper.AppTemplateMapper;
import com.example.devforge.service.TemplateImportService;
import com.example.devforge.service.TemplateImportService.ImportResult;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
@RequestMapping("/workspaces/{workspaceId}/templates")
public class WorkspaceTemplateController {

  private final TemplateImportService imports;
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

  private static UUID keycloakId(Jwt jwt) {
    return UUID.fromString(Objects.requireNonNull(jwt.getSubject()));
  }
}
