package com.example.devforge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record TemplateImportRequest(
    @NotBlank
        @Pattern(
            regexp = "^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$",
            message = "Use owner/repository, for example acme/templates")
        String repository,
    @Pattern(regexp = "^[A-Za-z0-9_./-]{0,250}$", message = "Not a valid branch, tag or commit")
        String ref,
    @Size(max = 300) String path) {}
