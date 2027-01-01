package com.example.devforge.dto;

import com.example.devforge.entity.ServiceStatus;
import java.io.Serializable;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AppServiceResponse(
    UUID id,
    String name,
    String description,
    String repositoryUrl,
    String repositoryOwner,
    String failureReason,
    ServiceStatus status,
    TemplateVersionResponse templateVersion,
    UserResponseDto owner,
    WorkspaceSummaryResponse workspace,
    Instant createdAt,
    Instant updatedAt,
    List<String> repositoryWarnings)
    implements Serializable {}
