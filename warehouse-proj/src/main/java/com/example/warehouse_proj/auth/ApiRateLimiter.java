package com.example.warehouse_proj.auth;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caps how many API requests one caller may make per minute: signed-in people are counted by account, everyone else
 * by address. A limit of 0 or less switches that cap off. Wrong passwords have their own, stricter limit (see
 * LoginRateLimiter).
 *
 * <p>The counts live in memory, which suits a single server; several instances would need a shared store.
 */
@Component
public class ApiRateLimiter {

    static final Duration WINDOW = Duration.ofMinutes(1);
    /** Above this many tracked callers, finished windows are swept out. */
    private static final int SWEEP_THRESHOLD = 10_000;

    private record Window(Instant start, int count) {
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final int perUser;
    private final int perAddress;
    private final Clock clock;

    @Autowired
    public ApiRateLimiter(
            @Value("${app.rate-limit.per-user:300}") int perUser,
            @Value("${app.rate-limit.per-address:60}") int perAddress) {
        this(perUser, perAddress, Clock.systemUTC());
    }

    ApiRateLimiter(int perUser, int perAddress, Clock clock) {
        this.perUser = perUser;
        this.perAddress = perAddress;
        this.clock = clock;
    }

    /**
     * Counts one request.
     *
     * @param userId  the signed-in account, or null
     * @param address where the request came from, used when nobody is signed in
     * @return 0 if the request may go ahead, otherwise how many seconds to wait
     */
    public long secondsToWait(String userId, String address) {
        int limit = userId != null ? perUser : perAddress;
        if (limit <= 0) {
            return 0;
        }
        Instant now = clock.instant();
        if (windows.size() > SWEEP_THRESHOLD) {
            windows.values().removeIf(window -> isOver(window, now));
        }
        String key = userId != null ? "user|" + userId : "address|" + address;
        Window window = windows.compute(key, (k, old) -> old == null || isOver(old, now)
                ? new Window(now, 1)
                : new Window(old.start(), old.count() + 1));
        if (window.count() <= limit) {
            return 0;
        }
        long millis = Duration.between(now, window.start().plus(WINDOW)).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }

    private static boolean isOver(Window window, Instant now) {
        return !window.start().plus(WINDOW).isAfter(now);
    }
}
