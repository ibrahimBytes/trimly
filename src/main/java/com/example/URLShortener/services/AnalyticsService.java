//src/main/java/com/example/URLShortener/services/AnalyticsService.java
package com.example.URLShortener.services;

import com.example.URLShortener.dto.AnalyticsDashboardResponse;
import com.example.URLShortener.dto.AnalyticsResponse;
import com.example.URLShortener.models.ClickEvent;
import com.example.URLShortener.models.URL;
import com.example.URLShortener.models.User;
import com.example.URLShortener.repository.ClickEventRepository;
import com.example.URLShortener.repository.UrlRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final ClickEventRepository clickEventRepository;
    private final UrlRepository urlRepository;

    @Value("${app.public-base-url:http://localhost:8080}")
    private String publicBaseUrl;

    private static final int PER_LINK_CHART_DAYS = 30;

    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final DateTimeFormatter CHART_DATE_FORMATTER =
            DateTimeFormatter.ISO_LOCAL_DATE;

    // -------------------------------------------------------------------------
    // Record click
    // -------------------------------------------------------------------------

    @Transactional
    public void recordClick(
            String shortUrl,
            HttpServletRequest request) {

        String ipAddress =
                request.getHeader("X-Forwarded-For");

        if (ipAddress == null
                || ipAddress.isBlank()
                || "unknown".equalsIgnoreCase(ipAddress.trim())) {

            ipAddress = request.getRemoteAddr();
        } else {
            ipAddress =
                    ipAddress.split(",")[0].trim();

            if (ipAddress.isEmpty()
                    || "unknown".equalsIgnoreCase(ipAddress)) {

                ipAddress = request.getRemoteAddr();
            }
        }

        String userAgent =
                request.getHeader("User-Agent");

        ClickEvent event =
                ClickEvent.builder()
                        .shortUrl(shortUrl)
                        .ipAddress(ipAddress)
                        .userAgent(userAgent)
                        .clickedAt(LocalDateTime.now())
                        .build();

        clickEventRepository.save(event);
    }

    // -------------------------------------------------------------------------
    // Analytics for one short URL
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AnalyticsResponse getStats(String shortUrl, User owner) {
        return getStats(shortUrl, owner, LocalDate.now());
    }

    AnalyticsResponse getStats(String shortUrl, User owner, LocalDate today) {

        /*
         * IMPORTANT:
         *
         * We first verify that this short URL belongs to the
         * authenticated user.
         *
         * This prevents User A from requesting analytics for
         * User B's short URL.
         */
        urlRepository
                .findByShortUrlAndOwner(
                        shortUrl,
                        owner
                )
                .orElseThrow(
                        () -> new UrlService.UrlNotFoundException(
                                "Short URL not found: " + shortUrl
                        )
                );

        long totalClicks =
                clickEventRepository.countByShortUrl(shortUrl);

        List<ClickEvent> recentEvents =
                clickEventRepository
                        .findTop50ByShortUrlOrderByClickedAtDescIdDesc(shortUrl);

        List<AnalyticsResponse.ClickDetails> details =
                recentEvents.stream()
                        .limit(50)
                        .map(event ->
                                AnalyticsResponse.ClickDetails.builder()
                                        .ipAddress(
                                                event.getIpAddress()
                                        )
                                        .userAgent(
                                                event.getUserAgent()
                                        )
                                        .clickedAt(
                                                event.getClickedAt()
                                                        .format(FORMATTER)
                                        )
                                        .build()
                        )
                        .collect(Collectors.toList());

        // Match workspace analytics: 30 calendar days including today, in the
        // server-local calendar used by the stored timestamp without time zone.
        LocalDate firstDay = today.minusDays(PER_LINK_CHART_DAYS - 1L);
        Map<LocalDate, Long> counts = dailyClickCounts(
                clickEventRepository.countClicksByDayBetweenForShortUrls(
                        List.of(shortUrl), firstDay.atStartOfDay(),
                        today.plusDays(1).atStartOfDay()));
        List<AnalyticsResponse.DailyClick> dailyClicks = firstDay
                .datesUntil(today.plusDays(1))
                .map(day -> AnalyticsResponse.DailyClick.builder()
                        .date(day.format(CHART_DATE_FORMATTER))
                        .clicks(counts.getOrDefault(day, 0L))
                        .build())
                .toList();

        return AnalyticsResponse.builder()
                .shortUrl(shortUrl)
                .totalClicks(totalClicks)
                .clicksToday(counts.getOrDefault(today, 0L))
                .dailyClicks(dailyClicks)
                .recentClicks(details)
                .build();
    }

    // -------------------------------------------------------------------------
    // Dashboard analytics
    // GET /api/analytics
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public AnalyticsDashboardResponse getDashboardAnalytics(
            User owner) {

        return getDashboardAnalytics(owner, 30);
    }

    /**
     * Builds a dashboard for the requested number of calendar days, including
     * today. All range-sensitive values use the same [start, tomorrow) window.
     */
    @Transactional(readOnly = true)
    public AnalyticsDashboardResponse getDashboardAnalytics(
            User owner,
            int days) {

        if (days < 1 || days > 90) {
            throw new IllegalArgumentException(
                    "Analytics days must be between 1 and 90"
            );
        }

        LocalDate today =
                LocalDate.now();

        LocalDateTime start =
                today
                        .minusDays(days - 1L)
                        .atStartOfDay();

        LocalDateTime tomorrow =
                today
                        .plusDays(1)
                        .atStartOfDay();

        // ---------------------------------------------------------------------
        // Get URLs owned by the authenticated user
        // ---------------------------------------------------------------------

        List<URL> urls =
                urlRepository.findByOwner(owner);

        List<String> shortCodes =
                urls.stream()
                        .map(URL::getShortUrl)
                        .filter(Objects::nonNull)
                        .toList();

        // ---------------------------------------------------------------------
        // Click counts
        //
        // Fetch aggregate counts once and reuse them for both:
        //   - total clicks
        //   - top links
        // ---------------------------------------------------------------------

        final Map<String, Long> clickCounts;

        if (shortCodes.isEmpty()) {

            clickCounts =
                    Map.of();

        } else {

            clickCounts =
                    clickEventRepository
                            .countClicksByShortUrlsBetween(
                                    shortCodes,
                                    start,
                                    tomorrow
                            )
                            .stream()
                            .collect(
                                    Collectors.toMap(
                                            row ->
                                                    (String) row[0],
                                            row ->
                                                    ((Number) row[1])
                                                            .longValue()
                                    )
                            );
        }

        long totalClicks =
                clickCounts.values()
                        .stream()
                        .mapToLong(Long::longValue)
                        .sum();

        // ---------------------------------------------------------------------
        // Clicks today
        // ---------------------------------------------------------------------

        long clicksToday;

        if (shortCodes.isEmpty()) {

            clicksToday = 0L;

        } else {

            clicksToday =
                    clickEventRepository
                            .countClicksBetweenForShortUrls(
                                    shortCodes,
                                    today.atStartOfDay(),
                                    tomorrow
                            );
        }

        // ---------------------------------------------------------------------
        // Links created
        // ---------------------------------------------------------------------

        long linksCreated =
                urls.stream()
                        .map(URL::getCreatedAt)
                        .filter(Objects::nonNull)
                        .filter(createdAt ->
                                !createdAt.isBefore(start)
                                        && createdAt.isBefore(tomorrow)
                        )
                        .count();

        // ---------------------------------------------------------------------
        // Daily clicks
        // ---------------------------------------------------------------------

        List<Object[]> dailyRows;

        if (shortCodes.isEmpty()) {

            dailyRows = List.of();

        } else {

            dailyRows =
                    clickEventRepository
                            .countClicksByDayBetweenForShortUrls(
                                    shortCodes,
                                    start,
                                    tomorrow
                            );
        }

        Map<LocalDate, Long> clicksByDay = dailyClickCounts(dailyRows);

        List<AnalyticsDashboardResponse.DailyClick> dailyClicks =
                new ArrayList<>();

        LocalDate current =
                start.toLocalDate();

        while (!current.isAfter(today)) {

            long clicks =
                    clicksByDay.getOrDefault(
                            current,
                            0L
                    );

            dailyClicks.add(
                    AnalyticsDashboardResponse.DailyClick.builder()
                            .date(
                                    current.format(
                                            CHART_DATE_FORMATTER
                                    )
                            )
                            .clicks(clicks)
                            .build()
            );

            current =
                    current.plusDays(1);
        }

        // ---------------------------------------------------------------------
        // Top links
        // ---------------------------------------------------------------------

        List<AnalyticsDashboardResponse.TopLink> topLinks =
                urls.stream()
                        .filter(
                                url ->
                                        url.getShortUrl() != null
                        )
                        .map(
                                url ->
                                        AnalyticsDashboardResponse.TopLink
                                                .builder()
                                                .shortCode(
                                                        url.getShortUrl()
                                                )
                                                .shortUrl(
                                                        buildShortUrl(
                                                                url.getShortUrl()
                                                        )
                                                )
                                                .longUrl(
                                                        url.getLongUrl()
                                                )
                                                .clicks(
                                                        clickCounts
                                                                .getOrDefault(
                                                                        url.getShortUrl(),
                                                                        0L
                                                                )
                                                )
                                                .build()
                        )
                        .sorted(
                                Comparator.comparingLong(
                                        AnalyticsDashboardResponse.TopLink
                                                ::getClicks
                                ).reversed()
                        )
                        .limit(5)
                        .toList();

        // ---------------------------------------------------------------------
        // Dashboard response
        // ---------------------------------------------------------------------

        return AnalyticsDashboardResponse.builder()
                .totalClicks(totalClicks)
                .clicksToday(clicksToday)
                .linksCreated(linksCreated)
                .dailyClicks(dailyClicks)
                .topLinks(topLinks)
                .build();
    }

    // -------------------------------------------------------------------------
    // Short URL builder
    // -------------------------------------------------------------------------

    private String buildShortUrl(
            String shortCode) {

        return publicBaseUrl.replaceAll("/+$", "") + "/" + shortCode;
    }
    private static Map<LocalDate, Long> dailyClickCounts(List<Object[]> rows) {
        Map<LocalDate, Long> counts = new HashMap<>();
        for (Object[] row : rows) {
            Object date = row[0];
            LocalDate day = date instanceof java.sql.Date sqlDate
                    ? sqlDate.toLocalDate()
                    : date instanceof LocalDate localDate
                    ? localDate
                    : LocalDate.parse(date.toString());
            counts.put(day, ((Number) row[1]).longValue());
        }
        return counts;
    }

}
