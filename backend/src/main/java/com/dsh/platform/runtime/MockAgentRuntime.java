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
        emit("turn/start", MAPPER.createObjectNode().put("turn", 1));
        emitUser(text);
        boolean workflow = text.contains("[[WORKFLOW_STAGE:");
        if (!workflow) {
            scheduler.schedule(() -> emitAssistant(text, true, false), 150, TimeUnit.MILLISECONDS);
            scheduler.schedule(() -> emitTool("read", "{\"path\":\"dws_sales_daily.sql\"}",
                    "SELECT dt, gmv, uv FROM dws.dws_sales_daily"), 320, TimeUnit.MILLISECONDS);
            scheduler.schedule(() -> emitTool("glob", "{\"pattern\":\"*.sql\"}",
                    "dwd_order_detail.sql\ndws_sales_daily.sql"), 460, TimeUnit.MILLISECONDS);
            scheduler.schedule(() -> emitAssistant(text, false, true), 720, TimeUnit.MILLISECONDS);
        } else {
            scheduler.schedule(() -> emitAssistant(text, false, true), 300, TimeUnit.MILLISECONDS);
        }
        scheduler.schedule(() -> {
            ObjectNode data = MAPPER.createObjectNode();
            data.put("turn", 1);
            data.put("reason", "completed");
            emit("turn/end", data);
        }, workflow ? 900 : 1300, TimeUnit.MILLISECONDS);
    }

    private void emitTool(String name, String arguments, String result) {
        String callId = "call-" + UUID.randomUUID();
        ObjectNode call = MAPPER.createObjectNode();
        call.put("turn", 1);
        call.put("step", 1);
        call.put("callId", callId);
        call.put("name", name);
        call.put("arguments", arguments);
        emit("tool/call", call);

        ObjectNode response = MAPPER.createObjectNode();
        response.put("turn", 1);
        response.put("step", 1);
        response.put("callId", callId);
        ObjectNode message = MAPPER.createObjectNode();
        message.put("role", "tool");
        message.putArray("content").addObject().put("type", "text").put("text", result);
        response.set("message", message);
        emit("tool/result", response);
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

    private void emitAssistant(String text, boolean includeReasoning, boolean includeText) {
        ObjectNode data = MAPPER.createObjectNode();
        data.put("turn", 1);
        data.put("step", 1);
        ObjectNode message = MAPPER.createObjectNode();
        message.put("id", "msg-" + UUID.randomUUID());
        message.put("role", "assistant");
        ArrayNode content = message.putArray("content");
        if (includeReasoning) {
            content.addObject()
                    .put("type", "reasoning")
                    .put("text", "先读取工作区中的 SQL 文件，确认表级读写关系，再整理加工链路和风险点。");
        }
        if (includeText) {
            content.addObject()
                    .put("type", "text")
                    .put("text", mockReply(text));
        }
        message.set("source", MAPPER.createObjectNode().put("kind", "model"));
        data.set("message", message);
        data.putArray("stream");
        emit("assistant/message", data);
    }

    private String mockReply(String prompt) {
        if (prompt.contains("[[WORKFLOW_STAGE:TEST_POINTS]]")) {
            return """
                    {"schemaVersion":1,"assumptions":[{"id":"assumption-date","statement":"业务日期按 SQL 中的分区字段解释；请确认具体时区和边界。","status":"NEEDS_CONFIRMATION"}],"testPoints":[{"id":"point-null-amount","description":"验证金额为空、为零或负数时的过滤与目标表结果。","risk":"MEDIUM","targetFields":["amount"],"profileRiskIds":[],"assertionIds":[]},{"id":"point-join-cardinality","description":"验证订单与商品关联后行数没有异常膨胀或丢失。","risk":"HIGH","targetFields":["order_id","category"],"profileRiskIds":[],"assertionIds":[]}],"unresolvedQuestions":[{"id":"question-duplicate-product","statement":"product_id 是否应在商品维表中唯一？","status":"NEEDS_CONFIRMATION"}]}""";
        }
        if (prompt.contains("[[WORKFLOW_STAGE:ASSERTIONS]]")) {
            return mockAssertionReply(prompt);
        }
        return "【Mock 模式】已收到：" + prompt + "\n\n配置 Docker 运行时后将由真实 DSH 处理。";
    }

    private String mockAssertionReply(String prompt) {
        ObjectNode response = MAPPER.createObjectNode();
        response.put("schemaVersion", 1);
        ArrayNode assertions = response.putArray("assertions");
        try {
            int marker = prompt.lastIndexOf("输入 JSON：");
            JsonNode input = MAPPER.readTree(prompt.substring(marker + "输入 JSON：".length()).trim());
            JsonNode points = input.path("approvedTestPoints").path("testPoints");
            int index = 1;
            for (JsonNode point : points) {
                ObjectNode assertion = assertions.addObject();
                assertion.put("id", "mock-assertion-" + index);
                assertion.put("description", "为测试要点生成只读断言草案：" + point.path("description").asText());
                assertion.put("sql", "SELECT COUNT(*) AS violations FROM target_table WHERE 1 = 0");
                assertion.put("risk", point.path("risk").asText("MEDIUM"));
                assertion.putArray("testPointIds").add(point.path("id").asText());
                index++;
            }
        } catch (Exception ignored) {
            // Return a shape-valid empty response; the stage validator will explain
            // that mock input could not be mapped to approved test points.
        }
        try {
            return MAPPER.writeValueAsString(response);
        } catch (Exception e) {
            return "{}";
        }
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
