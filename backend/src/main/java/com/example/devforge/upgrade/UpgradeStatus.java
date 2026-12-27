package com.example.devforge.upgrade;

import java.util.UUID;

public record UpgradeStatus(
    UUID currentVersionId,
    String currentVersion,
    UUID latestVersionId,
    String latestVersion,
    boolean available,
    boolean comparable,
    boolean canOpenPullRequest,
    String pullRequestUrl) {}
