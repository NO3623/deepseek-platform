package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;

import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** Validation and masking for notification targets, with basic SSRF protection. */
public final class NotificationTargets {

    public static final String CHANNEL_NONE = "NONE";
    public static final String CHANNEL_WEBHOOK = "WEBHOOK";
    public static final String CHANNEL_EMAIL = "EMAIL";

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private NotificationTargets() {
    }

    public static String normalizeChannel(String raw) {
        if (raw == null || raw.isBlank()) {
            return CHANNEL_NONE;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!CHANNEL_NONE.equals(value) && !CHANNEL_WEBHOOK.equals(value) && !CHANNEL_EMAIL.equals(value)) {
            throw ApiException.badRequest("通知方式必须是 NONE / WEBHOOK / EMAIL");
        }
        return value;
    }

    public static String validateAndNormalize(String channel, String target, boolean allowPrivate) {
        if (CHANNEL_NONE.equals(channel)) {
            return null;
        }
        String value = target == null ? "" : target.trim();
        if (value.isEmpty()) {
            throw ApiException.badRequest("请填写通知目标");
        }
        if (value.length() > 2000) {
            throw ApiException.badRequest("通知目标过长");
        }
        if (CHANNEL_EMAIL.equals(channel)) {
            if (!EMAIL.matcher(value).matches()) {
                throw ApiException.badRequest("邮箱地址格式无效");
            }
            return value;
        }
        if (CHANNEL_WEBHOOK.equals(channel)) {
            validateWebhook(value, allowPrivate);
            return value;
        }
        throw ApiException.badRequest("不支持的通知方式");
    }

    public static void validateWebhook(String value, boolean allowPrivate) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Webhook 地址格式无效");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw ApiException.badRequest("Webhook 必须是 http/https 地址");
        }
        if (uri.getUserInfo() != null) {
            throw ApiException.badRequest("Webhook 地址不能包含用户信息");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw ApiException.badRequest("Webhook 主机无效");
        }
        if (allowPrivate) {
            return;
        }
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.equals("localhost") || lower.endsWith(".localhost") || lower.equals("0.0.0.0")
                || lower.equals("[::1]")) {
            throw ApiException.badRequest("Webhook 不允许指向本机或私有网络");
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                        || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                        || address.isMulticastAddress()) {
                    throw ApiException.badRequest("Webhook 不允许指向本机或私有网络");
                }
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.badRequest("Webhook 主机无法解析");
        }
    }

    public static String hint(String channel, String target) {
        if (target == null || target.isBlank() || CHANNEL_NONE.equals(channel)) {
            return null;
        }
        String value = target.trim();
        if (CHANNEL_EMAIL.equals(channel)) {
            int at = value.indexOf('@');
            if (at <= 0) {
                return "***";
            }
            return value.charAt(0) + "***" + value.substring(at);
        }
        try {
            URI uri = URI.create(value);
            String host = uri.getHost() == null ? "***" : uri.getHost();
            String port = uri.getPort() > 0 ? ":" + uri.getPort() : "";
            return uri.getScheme() + "://" + host + port + "/…";
        } catch (Exception e) {
            return "***";
        }
    }
}
