package com.example.devforge.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.Serializable;
import java.util.List;

/** Repository settings chosen at creation; they apply to every template. */
public record RepositoryOptions(
    @Pattern(regexp = "^(private|public)$", message = "Visibility must be private or public")
        String visibility,
    @Size(max = 100)
        @Pattern(
            regexp = "^(?!-)(?!/)(?!.*//)(?!.*\\.\\.)(?!.*/$)(?!.*\\.lock$)[A-Za-z0-9._/-]+$",
            message = "Default branch is not a valid branch name")
        String defaultBranch,
    boolean protectDefaultBranch,
    @Size(max = 20, message = "At most 20 topics")
        List<
                @Pattern(
                    regexp = "^[a-z0-9][a-z0-9-]{0,49}$",
                    message =
                        "Topics are lowercase letters, numbers and hyphens, up to 50 characters")
                String>
            topics,
    @Pattern(
            regexp =
                "^(mit|apache-2\\.0|gpl-3\\.0|agpl-3\\.0|lgpl-3\\.0|bsd-2-clause|bsd-3-clause|mpl-2\\.0|unlicense)$",
            message = "Unsupported license")
        String license,
    boolean codeOwners)
    implements Serializable {

  public static final String PRIVATE = "private";

  public String visibilityOrDefault() {
    return visibility == null ? PRIVATE : visibility;
  }
}
