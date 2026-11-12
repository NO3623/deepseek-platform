package com.dsh.platform.runtime;

import com.dsh.platform.domain.ChatSession;

import java.util.UUID;

/**
 * Starts harness processes/containers. Implementations decide where the runtime executes.
 */
public interface AgentRuntimeProvider {

    AgentRuntime start(ChatSession session, RuntimeListener listener);

    /** Best effort cleanup of anything left behind for a session. */
    default void cleanup(UUID sessionId) {
    }
}
