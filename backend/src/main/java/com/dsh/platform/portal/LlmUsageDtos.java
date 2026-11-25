package com.dsh.platform.portal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class LlmUsageDtos {
    private LlmUsageDtos() {
    }

    /** Internal proxy-to-backend report; contains counts only, never prompt/response text. */
    public record UsageReport(
            UUID requestId,
            UUID userId,
            Long inputTokens,
            Long outputTokens,
            Long cacheReadInputTokens,
            Long cacheCreationInputTokens
    ) {
    }

    public record DailyUsage(
            LocalDate date,
            long inputTokens,
            long outputTokens,
            long cacheReadInputTokens,
            long cacheCreationInputTokens,
            long totalTokens,
            long requests
    ) {
    }

    public record UserUsageTrend(
            UUID userId,
            String displayName,
            int days,
            LocalDate from,
            LocalDate to,
            long inputTokens,
            long outputTokens,
            long cacheReadInputTokens,
            long cacheCreationInputTokens,
            long totalTokens,
            long requests,
            List<DailyUsage> points
    ) {
    }
}
