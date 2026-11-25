package com.dsh.platform.auth;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Small per-instance guard against repeated password guesses. */
@Component
public class LoginAttemptLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int MAX_PER_ACCOUNT_AND_IP = 5;
    private static final int MAX_PER_IP = 30;

    private final Map<String, ArrayDeque<Instant>> failures = new ConcurrentHashMap<>();

    public boolean allowed(String ip, String username) {
        Instant now = Instant.now();
        return count(key("ip", ip), now) < MAX_PER_IP
                && count(key("account", ip + "|" + username), now) < MAX_PER_ACCOUNT_AND_IP;
    }

    public void failed(String ip, String username) {
        Instant now = Instant.now();
        add(key("ip", ip), now);
        add(key("account", ip + "|" + username), now);
        if (failures.size() > 10_000) {
            failures.entrySet().removeIf(entry -> isExpired(entry.getValue(), now));
        }
    }

    public void succeeded(String ip, String username) {
        failures.remove(key("account", ip + "|" + username));
    }

    private int count(String key, Instant now) {
        ArrayDeque<Instant> bucket = failures.get(key);
        if (bucket == null) return 0;
        synchronized (bucket) {
            prune(bucket, now);
            if (bucket.isEmpty()) failures.remove(key, bucket);
            return bucket.size();
        }
    }

    private void add(String key, Instant now) {
        ArrayDeque<Instant> bucket = failures.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (bucket) {
            prune(bucket, now);
            bucket.addLast(now);
        }
    }

    private void prune(ArrayDeque<Instant> bucket, Instant now) {
        Instant threshold = now.minus(WINDOW);
        while (!bucket.isEmpty() && bucket.peekFirst().isBefore(threshold)) {
            bucket.removeFirst();
        }
    }

    private boolean isExpired(ArrayDeque<Instant> bucket, Instant now) {
        synchronized (bucket) {
            prune(bucket, now);
            return bucket.isEmpty();
        }
    }

    private String key(String kind, String value) {
        return kind + ":" + (value == null || value.isBlank()
                ? "unknown" : value.trim().toLowerCase(Locale.ROOT));
    }
}
