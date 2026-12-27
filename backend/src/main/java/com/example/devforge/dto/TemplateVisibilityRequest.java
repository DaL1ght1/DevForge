package com.example.devforge.dto;

import com.example.devforge.entity.TemplateVisibility;
import jakarta.validation.constraints.NotNull;

public record TemplateVisibilityRequest(@NotNull TemplateVisibility visibility) {}
