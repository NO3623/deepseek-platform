package com.dsh.platform.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Models exposed by the OpenCode Go gateway. Session model names are normalized to
 * the bare ids accepted by the Anthropic-compatible Messages endpoint.
 */
public final class ModelCatalog {

    public static final String DEFAULT_MODEL = "deepseek-v4.1-flash";

    private static final List<Map<String, String>> MODELS = List.of(
            model("deepseek-v4.1-flash", "DeepSeek V4.1 Flash"),
            model("deepseek-v4-pro", "DeepSeek V4 Pro"),
            model("kimi-k3.1-pro", "Kimi K3.1 Pro"),
            model("qwen4-max", "Qwen4 Max"),
            model("minimax-m3.1-flash", "MiniMax M3.1 Flash")
    );

    private ModelCatalog() {
    }

    public static List<Map<String, String>> models() {
        return MODELS;
    }

    /**
     * Accepts legacy aliases and the provider-prefixed form used in OpenCode config.
     */
    public static String resolve(String model) {
        if (model == null || model.isBlank()) {
            return DEFAULT_MODEL;
        }
        String value = model.trim();
        if (value.startsWith("opencode-go/")) {
            value = value.substring("opencode-go/".length());
        }
        return switch (value) {
            case "deepseek-flash", "deepseek-v4.1-flash-1017" -> DEFAULT_MODEL;
            default -> value;
        };
    }

    private static Map<String, String> model(String id, String name) {
        Map<String, String> entry = new LinkedHashMap<>();
        entry.put("id", id);
        entry.put("name", name);
        return entry;
    }
}
