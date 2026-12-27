package com.example.devforge.dto;

import com.example.devforge.entity.BuildTool;
import com.example.devforge.entity.TemplateFramework;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.TemplateVisibility;
import java.time.Instant;
import java.util.UUID;

public record AppTemplateResponse(
    UUID id,
    String name,
    String description,
    String logo,
    TemplateLanguage language,
    TemplateFramework framework,
    BuildTool buildTool,
    UUID workspaceId,
    TemplateVisibility visibility,
    TemplateSourceType sourceType,
    String sourceRepo,
    String sourceRef,
    String sourcePath,
    Instant createdAt) {}
