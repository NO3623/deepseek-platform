package com.dsh.platform.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory harness used for UI development and smoke tests when Docker is unavailable.
 */
public class MockAgentRuntime implements AgentRuntime {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final UUID platformSessionId;
    private final String dshSessionId;
    private final RuntimeListener listener;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final AtomicLong seq;
    private volatile boolean alive = true;

    public MockAgentRuntime(UUID platformSessionId, String dshSessionId, RuntimeListener listener) {
        this(platformSessionId, dshSessionId, listener, 0);
    }

    public MockAgentRuntime(UUID platformSessionId, String dshSessionId, RuntimeListener listener, long initialSeq) {
        this.platformSessionId = platformSessionId;
        this.dshSessionId = dshSessionId;
        this.listener = listener;
        this.seq = new AtomicLong(initialSeq);
    }

    @Override
    public UUID platformSessionId() {
        return platformSessionId;
    }

    @Override
    public String workingDirectory() {
        return "/tmp/mock-workspace";
    }

    @Override
    public boolean alive() {
        return alive;
    }

    @Override
    public CompletableFuture<JsonNode> request(String method, Object params) {
        return request(method, params, Duration.ofSeconds(10));
    }

    @Override
    public CompletableFuture<JsonNode> request(String method, Object params, Duration timeout) {
        return switch (method) {
            case "initialize" -> CompletableFuture.completedFuture(serverInfo());
            case "session/resume" -> CompletableFuture.completedFuture(MAPPER.createObjectNode());
            case "session/query" -> {
                String text = extractText(params);
                emitConversation(text);
                ObjectNode result = MAPPER.createObjectNode();
                result.put("kind", "prompt");
                result.put("messageId", "mock-" + UUID.randomUUID());
                yield CompletableFuture.completedFuture(result);
            }
            case "shutdown" -> {
                close();
                yield CompletableFuture.completedFuture(MAPPER.createObjectNode());
            }
            default -> CompletableFuture.completedFuture(MAPPER.createObjectNode());
        };
    }

    @Override
    public void respond(String requestId, Object result) {
        // mock never asks questions
    }

    @Override
    public void close() {
        alive = false;
        scheduler.shutdownNow();
    }

    private void emitConversation(String text) {
        emitUser(text);
        emit("turn/start", MAPPER.createObjectNode());
        scheduler.schedule(() -> emitAssistant(text), 300, TimeUnit.MILLISECONDS);
        scheduler.schedule(() -> {
            ObjectNode data = MAPPER.createObjectNode();
            data.put("turn", 1);
            data.put("reason", "completed");
            emit("turn/end", data);
        }, 900, TimeUnit.MILLISECONDS);
    }

    private void emitUser(String text) {
        ObjectNode data = MAPPER.createObjectNode();
        data.put("turn", 1);
        ObjectNode message = MAPPER.createObjectNode();
        message.put("id", "user-" + UUID.randomUUID());
        message.put("role", "user");
        ArrayNode content = message.putArray("content");
        content.addObject().put("type", "text").put("text", text);
        data.set("message", message);
        emit("user/message", data);
    }

    private void emitAssistant(String text) {
        ObjectNode data = MAPPER.createObjectNode();
        data.put("turn", 1);
        data.put("step", 1);
        ObjectNode message = MAPPER.createObjectNode();
        message.put("id", "msg-" + UUID.randomUUID());
        message.put("role", "assistant");
        ArrayNode content = message.putArray("content");
        ObjectNode block = content.addObject();
        block.put("type", "text");
        block.put("text", "【Mock 模式】已收到：" + text + "\n\n配置 Docker 运行时后将由真实 DSH 处理。");
        message.set("source", MAPPER.createObjectNode().put("kind", "model"));
        data.set("message", message);
        data.putArray("stream");
        emit("assistant/message", data);
    }

    private void emit(String type, ObjectNode data) {
        ObjectNode event = MAPPER.createObjectNode();
        event.put("type", type);
        event.put("seq", seq.incrementAndGet());
        event.put("time", System.currentTimeMillis());
        event.set("data", data);
        ObjectNode params = MAPPER.createObjectNode();
        params.put("sessionId", dshSessionId);
        params.set("event", event);
        listener.onNotification("session.event", params);
    }

    private String extractText(Object params) {
        try {
            JsonNode node = MAPPER.valueToTree(params);
            JsonNode blocks = node.path("contentBlocks");
            if (blocks.isArray()) {
                for (JsonNode block : blocks) {
                    if ("text".equals(block.path("type").asText())) {
                        return block.path("text").asText();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private ObjectNode serverInfo() {
        ObjectNode result = MAPPER.createObjectNode();
        ObjectNode info = result.putObject("serverInfo");
        info.put("name", "deepseek-harness-sdk-runtime");
        info.put("version", "mock");
        return result;
    }
}
