package com.example.devforge.dto;

import com.example.devforge.entity.TemplateVersionStatus;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

public record TemplateVersionResponse(
    UUID id,
    String version,
    String sourcePath,
    TemplateVersionStatus status,
    boolean active,
    String artifactDigest,
    Instant createdAt)
    implements Serializable {}
