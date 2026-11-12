package com.dsh.platform.runtime;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class ProcessAgentRuntime implements AgentRuntime {

    private final UUID platformSessionId;
    private final String workingDirectory;
    private final Process process;
    private final JsonRpcConnection connection;
    private final Runnable cleanup;
    private volatile boolean alive = true;

    public ProcessAgentRuntime(UUID platformSessionId, String workingDirectory, Process process,
                               JsonRpcConnection connection, Runnable cleanup) {
        this.platformSessionId = platformSessionId;
        this.workingDirectory = workingDirectory;
        this.process = process;
        this.connection = connection;
        this.cleanup = cleanup;
    }

    @Override
    public UUID platformSessionId() {
        return platformSessionId;
    }

    @Override
    public String workingDirectory() {
        return workingDirectory;
    }

    @Override
    public boolean alive() {
        return alive && process.isAlive();
    }

    @Override
    public CompletableFuture<JsonNode> request(String method, Object params) {
        return connection.request(method, params);
    }

    @Override
    public CompletableFuture<JsonNode> request(String method, Object params, Duration timeout) {
        return connection.request(method, params, timeout);
    }

    @Override
    public void respond(String requestId, Object result) {
        connection.respond(requestId, result);
    }

    @Override
    public void close() {
        if (!alive) {
            return;
        }
        alive = false;
        try {
            connection.request("shutdown", null, Duration.ofSeconds(5)).get(6, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // shutdown is best effort; the process is terminated below
        }
        connection.close();
        try {
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
        if (cleanup != null) {
            try {
                cleanup.run();
            } catch (Exception ignored) {
            }
        }
    }

    /** Called by the provider's waiter thread when the process ends on its own. */
    public void markDead() {
        alive = false;
    }
}
