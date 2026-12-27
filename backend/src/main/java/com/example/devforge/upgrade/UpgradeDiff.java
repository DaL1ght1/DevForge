package com.example.devforge.upgrade;

import java.util.List;

public record UpgradeDiff(
    String fromVersion,
    String toVersion,
    String fromPreviewId,
    String toPreviewId,
    List<FileChange> changes,
    int unchanged) {

  public enum Change {
    ADDED,
    REMOVED,
    MODIFIED
  }

  public record FileChange(String path, Change change, boolean binary, int size) {}
}
