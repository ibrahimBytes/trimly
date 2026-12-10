package com.example.URLShortener.dto;

import lombok.Builder;
import lombok.Data;
import java.util.List;

@Data
@Builder
public class AnalyticsResponse {
    private String shortUrl;
    private long totalClicks;
    private long clicksToday;
    @Builder.Default
    private List<DailyClick> dailyClicks = List.of();
    private List<ClickDetails> recentClicks;

    @Data
    @Builder
    public static class DailyClick {
        private String date;
        private long clicks;
    }

    @Data
    @Builder
    public static class ClickDetails {
        private String ipAddress;
        private String userAgent;
        private String clickedAt;
    }
}
