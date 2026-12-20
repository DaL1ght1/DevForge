package com.example.devforge.live;

import java.time.Instant;
import java.util.UUID;

public record LiveEvent(UUID jobId, UUID serviceId, UUID applicationId, String stage, Instant at) {

  public static final String UPDATED = "UPDATED";

  public boolean isUpdate() {
    return UPDATED.equals(stage);
  }
}
