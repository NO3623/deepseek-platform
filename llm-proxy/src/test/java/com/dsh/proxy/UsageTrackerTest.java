package com.dsh.proxy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class UsageTrackerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void extractsUsageFromNonStreamingMessagesResponse() {
        UsageTracker tracker = new UsageTracker(mapper, false);
        feed(tracker, """
                {"id":"msg_1","content":[{"type":"text","text":"hello"}],
                 "usage":{"input_tokens":12,"output_tokens":7,
                 "cache_read_input_tokens":3,"cache_creation_input_tokens":2}}
                """);

        UsageTracker.Usage usage = tracker.finish();

        assertNotNull(usage);
        assertEquals(12, usage.inputTokens());
        assertEquals(7, usage.outputTokens());
        assertEquals(3, usage.cacheReadInputTokens());
        assertEquals(2, usage.cacheCreationInputTokens());
    }

    @Test
    void extractsInputAndOutputUsageFromStreamingEvents() {
        UsageTracker tracker = new UsageTracker(mapper, true);
        feed(tracker, """
                event: message_start
                data: {"type":"message_start","message":{"usage":{"input_tokens":21,"cache_read_input_tokens":5}}}

                event: content_block_delta
                data: {"type":"content_block_delta","delta":{"text":"some content"}}

                event: message_delta
                data: {"type":"message_delta","usage":{"output_tokens":9,"cache_creation_input_tokens":4}}

                event: message_stop
                data: {"type":"message_stop"}

                """);

        UsageTracker.Usage usage = tracker.finish();

        assertNotNull(usage);
        assertEquals(21, usage.inputTokens());
        assertEquals(9, usage.outputTokens());
        assertEquals(5, usage.cacheReadInputTokens());
        assertEquals(4, usage.cacheCreationInputTokens());
    }

    @Test
    void ignoresMalformedAndUnrelatedStreamEvents() {
        UsageTracker tracker = new UsageTracker(mapper, true);
        feed(tracker, """
                event: content_block_delta
                data: {"type":"content_block_delta","delta":{"text":"usage tokens"}}

                event: message_delta
                data: not-json

                """);

        assertNull(tracker.finish());
    }

    @Test
    void doesNotKeepOversizedNonStreamingBodiesInMemory() {
        UsageTracker tracker = new UsageTracker(mapper, false);
        byte[] chunk = new byte[1024 * 1024];
        for (int i = 0; i < 9; i++) {
            tracker.accept(chunk, 0, chunk.length);
        }

        assertNull(tracker.finish());
    }

    private void feed(UsageTracker tracker, String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        // Deliberately split input so the tracker handles arbitrary network chunk boundaries.
        for (int offset = 0; offset < bytes.length; ) {
            int length = Math.min(17, bytes.length - offset);
            tracker.accept(bytes, offset, length);
            offset += length;
        }
    }
}
