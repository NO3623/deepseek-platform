package com.dsh.platform.runtime;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Callbacks raised by a live harness connection.
 */
public interface RuntimeListener {

    /** JSON-RPC notification (no id) coming from the harness. */
    void onNotification(String method, JsonNode params);

    /** JSON-RPC request initiated by the harness; the client must answer it. */
    void onServerRequest(String requestId, String method, JsonNode params);

    /** Process/container exited. */
    void onExit(int exitCode);

    /** One line of harness stderr (already stripped of line separators). */
    void onStderr(String line);
}
