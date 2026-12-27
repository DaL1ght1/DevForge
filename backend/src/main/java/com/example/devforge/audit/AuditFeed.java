package com.example.devforge.audit;

import java.util.List;

public record AuditFeed(List<AuditEventResponse> items, String nextCursor) {}
