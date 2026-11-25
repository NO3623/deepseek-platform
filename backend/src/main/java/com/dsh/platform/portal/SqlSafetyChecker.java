package com.dsh.platform.portal;

import java.util.Locale;
import java.util.regex.Pattern;

/** Deterministic safety scan for assertion SQL before a real executor exists. */
public final class SqlSafetyChecker {

    private static final Pattern WRITE_KEYWORDS = Pattern.compile(
            "(?i)\\b(insert|update|delete|merge|drop|alter|create|truncate|grant|revoke|call|exec|execute|"
                    + "overwrite|vacuum|analyze|refresh)\\b");
    private static final Pattern NON_READ_HINTS = Pattern.compile(
            "(?i)(into\\s+outfile|into\\s+dumpfile|infile|load\\s+data|partition\\s*\\([^)]*\\)\\s*overwrite)");

    private SqlSafetyChecker() {
    }

    public record Result(boolean safe, String reason) {
    }

    public static Result check(String sql) {
        if (sql == null || sql.isBlank()) {
            return new Result(false, "断言 SQL 为空");
        }
        if (sql.length() > 50_000) {
            return new Result(false, "断言 SQL 超过 50000 个字符");
        }
        String text = stripLeadingComments(sql.trim());
        String upper = text.toUpperCase(Locale.ROOT);
        if (!upper.startsWith("SELECT") && !upper.startsWith("WITH")) {
            return new Result(false, "仅允许 SELECT / WITH 只读语句");
        }
        String withoutTrailing = text;
        while (withoutTrailing.endsWith(";")) {
            withoutTrailing = withoutTrailing.substring(0, withoutTrailing.length() - 1).trim();
        }
        if (withoutTrailing.contains(";")) {
            return new Result(false, "不允许多条 SQL 语句");
        }
        if (WRITE_KEYWORDS.matcher(withoutTrailing).find()) {
            return new Result(false, "检测到写操作或管理关键词");
        }
        if (NON_READ_HINTS.matcher(withoutTrailing).find()) {
            return new Result(false, "检测到非只读提示关键词");
        }
        return new Result(true, "只读语句通过安全扫描");
    }

    private static String stripLeadingComments(String sql) {
        String text = sql;
        while (true) {
            text = text.trim();
            if (text.startsWith("--")) {
                int newline = text.indexOf('\n');
                if (newline < 0) {
                    return "";
                }
                text = text.substring(newline + 1);
                continue;
            }
            if (text.startsWith("/*")) {
                int end = text.indexOf("*/");
                if (end < 0) {
                    return "";
                }
                text = text.substring(end + 2);
                continue;
            }
            return text;
        }
    }
}
