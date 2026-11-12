package com.dsh.platform.runtime;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.concurrent.CompletableFuture;

/**
 * One live harness instance bound to exactly one platform session.
 */
public interface AgentRuntime {

    java.util.UUID platformSessionId();

    /** Effective working directory as seen by the harness process. */
    String workingDirectory();

    boolean alive();

    CompletableFuture<JsonNode> request(String method, Object params);

    CompletableFuture<JsonNode> request(String method, Object params, java.time.Duration timeout);

    void respond(String requestId, Object result);

    /** Marks the runtime as no longer alive (called when the process exits on its own). */
    default void markDead() {
    }

    void close();
}
