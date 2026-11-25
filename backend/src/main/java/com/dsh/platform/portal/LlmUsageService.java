package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.LlmUsageEventEntity;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.LlmUsageEventRepository;
import com.dsh.platform.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class LlmUsageService {

    public static final ZoneId USAGE_ZONE = ZoneId.of("Asia/Shanghai");
    private static final long MAX_TOKENS_PER_FIELD = 1_000_000_000L;

    private final LlmUsageEventRepository usageRepository;
    private final UserRepository userRepository;

    @Transactional
    public void record(LlmUsageDtos.UsageReport report) {
        if (report == null || report.requestId() == null || report.userId() == null) {
            throw ApiException.badRequest("requestId 和 userId 必填");
        }
        long input = count(report.inputTokens(), "inputTokens");
        long output = count(report.outputTokens(), "outputTokens");
        long cacheRead = count(report.cacheReadInputTokens(), "cacheReadInputTokens");
        long cacheCreation = count(report.cacheCreationInputTokens(), "cacheCreationInputTokens");

        if (usageRepository.existsById(report.requestId())) {
            return;
        }
        if (!userRepository.existsById(report.userId())) {
            throw ApiException.notFound("用量对应的用户不存在");
        }

        LlmUsageEventEntity event = new LlmUsageEventEntity();
        event.setRequestId(report.requestId());
        event.setUserId(report.userId());
        event.setUsageDate(LocalDate.now(USAGE_ZONE));
        event.setInputTokens(input);
        event.setOutputTokens(output);
        event.setCacheReadInputTokens(cacheRead);
        event.setCacheCreationInputTokens(cacheCreation);
        usageRepository.save(event);
    }

    @Transactional(readOnly = true)
    public LlmUsageDtos.UserUsageTrend trend(UUID userId, int requestedDays) {
        int days = switch (requestedDays) {
            case 30, 180 -> requestedDays;
            default -> throw ApiException.badRequest("days 仅支持 30 或 180");
        };
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("用户不存在"));

        LocalDate to = LocalDate.now(USAGE_ZONE);
        LocalDate from = to.minusDays(days - 1L);
        Map<LocalDate, LlmUsageDtos.DailyUsage> byDate = new HashMap<>();
        for (Object[] row : usageRepository.aggregateByUserAndDate(userId, from, to)) {
            LocalDate date = (LocalDate) row[0];
            long input = number(row[1]);
            long output = number(row[2]);
            long cacheRead = number(row[3]);
            long cacheCreation = number(row[4]);
            byDate.put(date, daily(date, input, output, cacheRead, cacheCreation, number(row[5])));
        }

        List<LlmUsageDtos.DailyUsage> points = new ArrayList<>(days);
        long totalInput = 0;
        long totalOutput = 0;
        long totalCacheRead = 0;
        long totalCacheCreation = 0;
        long totalRequests = 0;
        for (int offset = 0; offset < days; offset++) {
            LocalDate date = from.plusDays(offset);
            LlmUsageDtos.DailyUsage point = byDate.getOrDefault(date, daily(date, 0, 0, 0, 0, 0));
            points.add(point);
            totalInput += point.inputTokens();
            totalOutput += point.outputTokens();
            totalCacheRead += point.cacheReadInputTokens();
            totalCacheCreation += point.cacheCreationInputTokens();
            totalRequests += point.requests();
        }
        long total = totalInput + totalOutput + totalCacheRead + totalCacheCreation;
        return new LlmUsageDtos.UserUsageTrend(userId, user.getDisplayName(), days, from, to,
                totalInput, totalOutput, totalCacheRead, totalCacheCreation, total, totalRequests, points);
    }

    @Transactional(readOnly = true)
    public Map<UUID, Long> totalsByUserForLast30Days() {
        LocalDate from = LocalDate.now(USAGE_ZONE).minusDays(29);
        Map<UUID, Long> totals = new HashMap<>();
        for (Object[] row : usageRepository.totalsByUserSince(from)) {
            totals.put((UUID) row[0], number(row[1]));
        }
        return totals;
    }

    @Scheduled(cron = "0 20 4 * * *", zone = "Asia/Shanghai")
    public void purgeOldUsageEvents() {
        int deleted = usageRepository.deleteOlderThan(LocalDate.now(USAGE_ZONE).minusDays(365));
        if (deleted > 0) {
            log.info("Purged {} LLM usage events older than 365 days", deleted);
        }
    }

    private long count(Long value, String name) {
        if (value == null || value < 0 || value > MAX_TOKENS_PER_FIELD) {
            throw ApiException.badRequest(name + " 必须在 0 到 " + MAX_TOKENS_PER_FIELD + " 之间");
        }
        return value;
    }

    private long number(Object value) {
        return value == null ? 0 : ((Number) value).longValue();
    }

    private LlmUsageDtos.DailyUsage daily(LocalDate date, long input, long output,
                                          long cacheRead, long cacheCreation, long requests) {
        return new LlmUsageDtos.DailyUsage(date, input, output, cacheRead, cacheCreation,
                input + output + cacheRead + cacheCreation, requests);
    }
}
