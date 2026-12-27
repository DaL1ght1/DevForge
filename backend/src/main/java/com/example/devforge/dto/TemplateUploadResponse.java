package com.example.devforge.dto;

import com.example.devforge.client.TemplateValidationReport.Issue;
import java.util.List;

public record TemplateUploadResponse(
    AppTemplateResponse template,
    TemplateVersionResponse version,
    boolean createdTemplate,
    boolean unchanged,
    List<Issue> warnings) {}
