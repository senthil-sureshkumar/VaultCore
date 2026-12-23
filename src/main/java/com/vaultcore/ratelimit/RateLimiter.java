package com.vaultcore.ratelimit;

import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Fixed-window counter in Redis: the first request creates the key with a time-to-live equal to the
 * window, every later request increments it. Over the limit = rejected until the key expires.
 *
 * The increment and the expiry are done in ONE Lua script. Redis runs a script atomically, so two
 * servers cannot interleave "INCR" and "EXPIRE" and leave a counter that never expires.
 *
 * Tradeoff: a fixed window allows a burst of up to 2x the limit across a window boundary
 * (e.g. 10 at 0:59 and 10 at 1:01). A sliding window avoids that but costs more memory and code.
 * For brute-force protection that is acceptable.
 *
 * If Redis is unreachable we FAIL OPEN (allow the request and log an error): a Redis outage should not
 * take the whole bank offline. For a stricter policy, fail closed by returning "not allowed" in the catch.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private static final String LUA = """
            local count = redis.call('INCR', KEYS[1])
            local ttl = redis.call('TTL', KEYS[1])
            if count == 1 or ttl < 0 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
                ttl = tonumber(ARGV[1])
            end
            return {count, ttl}
            """;

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>(LUA, List.class);

    private final StringRedisTemplate redis;

    public RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Counts one request against "key" and says whether it is still within the limit. */
    @SuppressWarnings("unchecked")
    public RateLimitResult hit(String key, int limit, Duration window) {
        try {
            long seconds = Math.max(1, window.toSeconds());
            List<Long> result = (List<Long>) redis.execute(SCRIPT, List.of("rl:" + key), String.valueOf(seconds));
            long count = result.get(0);
            long ttl = Math.max(1, result.get(1));
            return new RateLimitResult(count <= limit, count, limit, ttl);
        } catch (RuntimeException e) {
            log.error("Rate limiter unavailable, failing open", e);
            return RateLimitResult.unchecked(limit);
        }
    }
}
