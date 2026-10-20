package com.codersanket.agroassist.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DashboardResponse(
        UUID farmerId,
        String farmerName,
        String district,
        String preferredLanguage,
        ActivitySummary activitySummary,
        List<RecentActivity> recentActivities) {

    public record ActivitySummary(
            long advisoryCount,
            long weatherCheckCount,
            long diseaseDetectionCount,
            long totalActivityCount) {
    }

    public record RecentActivity(
            UUID activityId,
            String type,
            String title,
            String summary,
            Instant createdAt) {
    }
}
