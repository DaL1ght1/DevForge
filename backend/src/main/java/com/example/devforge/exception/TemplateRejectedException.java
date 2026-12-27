package com.example.devforge.exception;

import com.example.devforge.client.TemplateValidationReport.Issue;
import java.util.List;
import lombok.Getter;

@Getter
public class TemplateRejectedException extends RuntimeException {

  private final transient List<Issue> issues;

  public TemplateRejectedException(String message, List<Issue> issues) {
    super(message);
    this.issues = List.copyOf(issues);
  }

  public TemplateRejectedException(String message) {
    this(message, List.of());
  }
}
