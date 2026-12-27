package com.example.devforge.dto;

import jakarta.validation.constraints.NotNull;

public record TemplateReviewRequest(@NotNull Boolean approve) {}
