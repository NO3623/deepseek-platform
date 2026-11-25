package com.dsh.proxy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Extracts Anthropic Messages usage while leaving response bytes untouched.
 * SSE mode only parses message_start/message_delta events; ordinary JSON mode
 * keeps a bounded copy of the response body.
 */
final class UsageTracker {

    private static final int MAX_SSE_LINE_BYTES = 256 * 1024;
    private static final int MAX_JSON_CAPTURE_BYTES = 8 * 1024 * 1024;

    private final ObjectMapper mapper;
    private final boolean eventStream;
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();
    private final ByteArrayOutputStream json = new ByteArrayOutputStream();

    private String eventName = "";
    private final StringBuilder eventData = new StringBuilder();
    private boolean lineOverflow;
    private boolean jsonOverflow;
    private boolean finished;
    private boolean hasUsage;
    private long inputTokens;
    private long outputTokens;
    private long cacheReadInputTokens;
    private long cacheCreationInputTokens;

    UsageTracker(ObjectMapper mapper, boolean eventStream) {
        this.mapper = mapper;
        this.eventStream = eventStream;
    }

    void accept(byte[] bytes, int offset, int length) {
        if (finished || length <= 0) return;
        if (!eventStream) {
            if (jsonOverflow) return;
            if (json.size() + length > MAX_JSON_CAPTURE_BYTES) {
                jsonOverflow = true;
                json.reset();
                return;
            }
            json.write(bytes, offset, length);
            return;
        }

        int end = offset + length;
        for (int i = offset; i < end; i++) {
            int value = bytes[i] & 0xff;
            if (value == '\n') {
                processLine();
                line.reset();
                lineOverflow = false;
            } else if (value != '\r' && !lineOverflow) {
                if (line.size() >= MAX_SSE_LINE_BYTES) {
                    lineOverflow = true;
                    line.reset();
                } else {
                    line.write(value);
                }
            }
        }
    }

    Usage finish() {
        if (finished) return result();
        finished = true;
        if (eventStream) {
            if (line.size() > 0 && !lineOverflow) processLine();
            processEvent();
        } else if (!jsonOverflow) {
            parseJsonUsage(json.toByteArray());
        }
        return result();
    }

    private void processLine() {
        if (lineOverflow) return;
        String value = line.toString(StandardCharsets.UTF_8);
        if (value.isEmpty()) {
            processEvent();
        } else if (value.startsWith("event:")) {
            eventName = value.substring(6).trim();
        } else if (value.startsWith("data:") && isUsageEvent()) {
            String data = value.substring(5);
            if (data.startsWith(" ")) data = data.substring(1);
            if (!eventData.isEmpty()) eventData.append('\n');
            if (eventData.length() + data.length() <= MAX_SSE_LINE_BYTES) {
                eventData.append(data);
            }
        }
    }

    private void processEvent() {
        if (eventData.length() > 0) {
            try {
                JsonNode node = mapper.readTree(eventData.toString());
                JsonNode usage = "message_start".equals(eventName)
                        ? node.path("message").path("usage")
                        : node.path("usage");
                applyUsage(usage);
            } catch (Exception ignored) {
                // Ignore malformed or non-usage SSE data; never affect the proxied response.
            }
        }
        eventName = "";
        eventData.setLength(0);
    }

    private boolean isUsageEvent() {
        return "message_start".equals(eventName) || "message_delta".equals(eventName);
    }

    private void parseJsonUsage(byte[] bytes) {
        try {
            JsonNode usage = mapper.readTree(bytes).path("usage");
            applyUsage(usage);
        } catch (Exception ignored) {
            // Non-JSON or oversized responses simply have no reportable usage.
        }
    }

    private void applyUsage(JsonNode usage) {
        if (usage == null || !usage.isObject()) return;
        boolean found = false;
        if (usage.hasNonNull("input_tokens")) {
            inputTokens = nonnegative(usage.path("input_tokens").asLong());
            found = true;
        }
        if (usage.hasNonNull("output_tokens")) {
            outputTokens = nonnegative(usage.path("output_tokens").asLong());
            found = true;
        }
        if (usage.hasNonNull("cache_read_input_tokens")) {
            cacheReadInputTokens = nonnegative(usage.path("cache_read_input_tokens").asLong());
            found = true;
        }
        if (usage.hasNonNull("cache_creation_input_tokens")) {
            cacheCreationInputTokens = nonnegative(usage.path("cache_creation_input_tokens").asLong());
            found = true;
        }
        hasUsage |= found;
    }

    private long nonnegative(long value) {
        return Math.max(0, value);
    }

    private Usage result() {
        return hasUsage
                ? new Usage(inputTokens, outputTokens, cacheReadInputTokens, cacheCreationInputTokens)
                : null;
    }

    record Usage(long inputTokens, long outputTokens,
                 long cacheReadInputTokens, long cacheCreationInputTokens) {
    }
}
