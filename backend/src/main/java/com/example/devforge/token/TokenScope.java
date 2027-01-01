package com.example.devforge.token;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

public enum TokenScope {
  SERVICES_READ("services:read"),
  SERVICES_WRITE("services:write"),
  TEMPLATES_READ("templates:read"),
  TEMPLATES_WRITE("templates:write");

  private final String value;

  TokenScope(String value) {
    this.value = value;
  }

  @JsonValue
  public String value() {
    return value;
  }

  @JsonCreator
  public static TokenScope of(String value) {
    return Arrays.stream(values())
        .filter(s -> s.value.equals(value))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown scope: " + value));
  }
}
