package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;
import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Cron normalization and next-run calculation for regression plans. */
public final class RegressionSchedule {

    public static final String DEFAULT_TIMEZONE = "Asia/Shanghai";

    private RegressionSchedule() {
    }

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim().replaceAll("\\s+", " ");
        String[] parts = trimmed.split(" ");
        if (parts.length == 5) {
            trimmed = "0 " + trimmed;
        } else if (parts.length != 6) {
            throw ApiException.badRequest("Cron 表达式必须是 5 段或 6 段");
        }
        try {
            CronExpression.parse(trimmed);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Cron 表达式无效：" + e.getMessage());
        }
        return trimmed;
    }

    public static ZoneId zone(String raw) {
        String value = raw == null || raw.isBlank() ? DEFAULT_TIMEZONE : raw.trim();
        try {
            return ZoneId.of(value);
        } catch (Exception e) {
            throw ApiException.badRequest("时区无效：" + value);
        }
    }

    public static Instant next(String cron, String timezone, Instant base) {
        if (cron == null || cron.isBlank()) {
            return null;
        }
        ZoneId zone = zone(timezone);
        ZonedDateTime from = (base == null ? Instant.now() : base).atZone(zone);
        ZonedDateTime next = CronExpression.parse(cron).next(from);
        return next == null ? null : next.toInstant();
    }
}
