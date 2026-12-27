package com.example.devforge.client;

import java.util.List;

public record TemplateValidationReport(List<Issue> issues, int profiles, int files, long bytes) {

  public record Issue(String severity, String path, String message) {

    public boolean isError() {
      return "error".equals(severity);
    }
  }

  public List<Issue> errors() {
    return issues == null ? List.of() : issues.stream().filter(Issue::isError).toList();
  }

  public List<Issue> warnings() {
    return issues == null ? List.of() : issues.stream().filter(i -> !i.isError()).toList();
  }
}
