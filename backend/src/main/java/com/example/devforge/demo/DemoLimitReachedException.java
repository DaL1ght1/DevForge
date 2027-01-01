package com.example.devforge.demo;

import java.time.Instant;
import lombok.Getter;

@Getter
public class DemoLimitReachedException extends RuntimeException {

  private final Instant resetsAt;

  public DemoLimitReachedException(int limit, Instant resetsAt) {
    super(
        "The demo allows "
            + limit
            + (limit == 1 ? " repository" : " repositories")
            + " per day. You can create the next one after "
            + resetsAt
            + ".");
    this.resetsAt = resetsAt;
  }
}
