package com.dsh.platform.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Newline delimited JSON-RPC 2.0 transport over a child process' stdin/stdout.
 */
public class JsonRpcConnection implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final OutputStream stdin;
    private final RuntimeListener listener;
    private final Map<String, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
    private final Map<String, JsonNode> inboundRequests = new ConcurrentHashMap<>();
    private final AtomicLong counter = new AtomicLong();
    private final Object writeLock = new Object();

    private volatile boolean closed;
    private Thread stdoutThread;
    private Thread stderrThread;

    public JsonRpcConnection(OutputStream stdin, RuntimeListener listener) {
        this.stdin = stdin;
        this.listener = listener;
    }

    public void start(InputStream stdout, InputStream stderr) {
        stdoutThread = new Thread(() -> pumpStdout(stdout), "dsh-jsonrpc-stdout");
        stdoutThread.setDaemon(true);
        stdoutThread.start();
        if (stderr != null) {
            stderrThread = new Thread(() -> pumpStderr(stderr), "dsh-jsonrpc-stderr");
            stderrThread.setDaemon(true);
            stderrThread.start();
        }
    }

    public CompletableFuture<JsonNode> request(String method, Object params) {
        return request(method, params, Duration.ofSeconds(30));
    }

    public CompletableFuture<JsonNode> request(String method, Object params, Duration timeout) {
        String id = "c" + counter.incrementAndGet();
        ObjectNode frame = MAPPER.createObjectNode();
        frame.put("jsonrpc", "2.0");
        frame.put("id", id);
        frame.put("method", method);
        if (params != null) {
            frame.set("params", MAPPER.valueToTree(params));
        }
        CompletableFuture<JsonNode> future = new CompletableFuture<>();
        pending.put(id, future);
        try {
            writeFrame(frame);
        } catch (IOException e) {
            pending.remove(id);
            future.completeExceptionally(new RuntimeException("Failed to write to harness: " + e.getMessage(), e));
            return future;
        }
        CompletableFuture<JsonNode> bounded = future.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
        bounded.whenComplete((value, error) -> {
            pending.remove(id);
            if (error instanceof TimeoutException) {
                // nothing else to do: the request is abandoned
            }
        });
        return bounded;
    }

    public void notify(String method, Object params) {
        ObjectNode frame = MAPPER.createObjectNode();
        frame.put("jsonrpc", "2.0");
        frame.put("method", method);
        if (params != null) {
            frame.set("params", MAPPER.valueToTree(params));
        }
        try {
            writeFrame(frame);
        } catch (IOException e) {
            throw new RuntimeException("Failed to write notification to harness", e);
        }
    }

    public void respond(String requestId, Object result) {
        ObjectNode frame = MAPPER.createObjectNode();
        frame.put("jsonrpc", "2.0");
        JsonNode originalId = inboundRequests.remove(requestId);
        frame.set("id", originalId != null ? originalId : MAPPER.getNodeFactory().textNode(requestId));
        frame.set("result", result == null ? MAPPER.createObjectNode() : MAPPER.valueToTree(result));
        try {
            writeFrame(frame);
        } catch (IOException e) {
            throw new RuntimeException("Failed to answer harness request", e);
        }
    }

    public void respondError(String requestId, int code, String message) {
        ObjectNode frame = MAPPER.createObjectNode();
        frame.put("jsonrpc", "2.0");
        JsonNode originalId = inboundRequests.remove(requestId);
        frame.set("id", originalId != null ? originalId : MAPPER.getNodeFactory().textNode(requestId));
        ObjectNode error = MAPPER.createObjectNode();
        error.put("code", code);
        error.put("message", message);
        frame.set("error", error);
        try {
            writeFrame(frame);
        } catch (IOException e) {
            throw new RuntimeException("Failed to answer harness request", e);
        }
    }

    private void writeFrame(ObjectNode frame) throws IOException {
        byte[] bytes = (MAPPER.writeValueAsString(frame) + "\n").getBytes(StandardCharsets.UTF_8);
        synchronized (writeLock) {
            if (closed) {
                throw new IOException("connection closed");
            }
            stdin.write(bytes);
            stdin.flush();
        }
    }

    private void pumpStdout(InputStream stream) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode node;
                try {
                    node = MAPPER.readTree(line);
                } catch (Exception parseError) {
                    // stdout must only carry protocol frames; surface anything else as a diagnostic
                    listener.onStderr("[non-json stdout] " + line);
                    continue;
                }
                dispatch(node);
            }
        } catch (IOException ignored) {
            // process ended
        } finally {
            failPending(new RuntimeException("harness connection closed"));
        }
    }

    private void dispatch(JsonNode node) {
        boolean hasMethod = node.hasNonNull("method");
        boolean hasId = node.hasNonNull("id");
        if (hasMethod && hasId) {
            String requestId = node.get("id").asText();
            inboundRequests.put(requestId, node.get("id"));
            listener.onServerRequest(requestId, node.get("method").asText(), node.get("params"));
            return;
        }
        if (hasMethod) {
            listener.onNotification(node.get("method").asText(), node.get("params"));
            return;
        }
        if (hasId) {
            String id = node.get("id").asText();
            CompletableFuture<JsonNode> future = pending.remove(id);
            if (future == null) {
                return;
            }
            if (node.has("error")) {
                JsonNode error = node.get("error");
                future.completeExceptionally(new JsonRpcException(
                        error.path("code").asInt(-32603),
                        error.path("message").asText("harness error"),
                        error.path("data")));
            } else {
                future.complete(node.path("result"));
            }
        }
    }

    private void pumpStderr(InputStream stream) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                listener.onStderr(line);
            }
        } catch (IOException ignored) {
            // process ended
        }
    }

    private void failPending(Throwable error) {
        for (String key : pending.keySet()) {
            CompletableFuture<JsonNode> future = pending.remove(key);
            if (future != null) {
                future.completeExceptionally(error);
            }
        }
    }

    @Override
    public void close() {
        closed = true;
        inboundRequests.clear();
        failPending(new RuntimeException("connection closed by platform"));
        if (stdoutThread != null) {
            stdoutThread.interrupt();
        }
        if (stderrThread != null) {
            stderrThread.interrupt();
        }
        try {
            stdin.close();
        } catch (IOException ignored) {
        }
    }

    public static class JsonRpcException extends RuntimeException {
        private final int code;
        private final JsonNode data;

        public JsonRpcException(int code, String message, JsonNode data) {
            super(message);
            this.code = code;
            this.data = data;
        }

        public int getCode() {
            return code;
        }

        public JsonNode getData() {
            return data;
        }
    }
}
