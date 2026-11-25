CREATE TABLE llm_usage_events (
    request_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    usage_date DATE NOT NULL,
    input_tokens BIGINT NOT NULL DEFAULT 0,
    output_tokens BIGINT NOT NULL DEFAULT 0,
    cache_read_input_tokens BIGINT NOT NULL DEFAULT 0,
    cache_creation_input_tokens BIGINT NOT NULL DEFAULT 0,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_llm_usage_events_nonnegative CHECK (
        input_tokens >= 0
        AND output_tokens >= 0
        AND cache_read_input_tokens >= 0
        AND cache_creation_input_tokens >= 0
    )
);

CREATE INDEX idx_llm_usage_user_date ON llm_usage_events(user_id, usage_date);
CREATE INDEX idx_llm_usage_date ON llm_usage_events(usage_date);
