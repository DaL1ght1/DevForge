package com.example.devforge.live;

import java.util.UUID;

public record ServiceChanged(UUID jobId, UUID serviceId, UUID applicationId) {}
