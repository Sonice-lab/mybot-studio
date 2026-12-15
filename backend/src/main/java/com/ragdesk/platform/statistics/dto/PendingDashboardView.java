package com.ragdesk.platform.statistics.dto;

import java.util.List;

// API-09-06 응답 {counts, workItems}
public record PendingDashboardView(PendingCounts counts, List<PendingWorkItem> workItems) {}
