package com.carecircle.api.common;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Fixed-window in-memory rate limiter. Good for a single API instance; replace the store with Redis
 * before running more than one instance (documented in DEVELOPMENT_STATUS.md).
 */
@Component
public class RateLimiter {
    private record Window(long windowStart, int count) {}

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    public void check(String key, int limit, long windowSeconds) {
        long now = clock.millis();
        long windowMs = windowSeconds * 1000;
        Window w = windows.compute(key, (k, old) -> {
            if (old == null || now - old.windowStart() >= windowMs) return new Window(now, 1);
            return new Window(old.windowStart(), old.count() + 1);
        });
        if (w.count() > limit) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many attempts. Please wait and try again.");
        }
        if (windows.size() > 100_000) {
            windows.entrySet().removeIf(e -> now - e.getValue().windowStart() >= windowMs);
        }
    }

    /** Test support. */
    public void reset() { windows.clear(); }
}
