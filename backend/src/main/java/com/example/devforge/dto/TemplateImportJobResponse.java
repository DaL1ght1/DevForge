package com.example.devforge.dto;

import com.example.devforge.client.TemplateValidationReport.Issue;
import com.example.devforge.entity.TemplateImportStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TemplateImportJobResponse(
    UUID id,
    String repository,
    String ref,
    String path,
    TemplateImportStatus status,
    String commitSha,
    UUID templateId,
    UUID templateVersionId,
    String version,
    boolean unchanged,
    String message,
    List<Issue> issues,
    Instant createdAt,
    Instant updatedAt) {}
