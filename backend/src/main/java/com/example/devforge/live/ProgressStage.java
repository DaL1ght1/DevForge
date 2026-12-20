package com.example.devforge.live;

import java.util.Arrays;
import java.util.Optional;

public enum ProgressStage {
  RENDERING(1),
  CREATING_REPOSITORY(2),
  PUSHING(3);

  private final short rank;

  ProgressStage(int rank) {
    this.rank = (short) rank;
  }

  public short rank() {
    return rank;
  }

  public static Optional<ProgressStage> parse(String value) {
    return Arrays.stream(values()).filter(s -> s.name().equals(value)).findFirst();
  }
}
