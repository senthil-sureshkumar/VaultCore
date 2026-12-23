package com.vaultcore.ratelimit;

/** count = how many requests this key has made in the current window, including this one. */
public record RateLimitResult(boolean allowed, long count, int limit, long retryAfterSeconds) {

    /** True only for the first request over the limit in a window: used to audit once, not per request. */
    public boolean firstRejection() {
        return count == (long) limit + 1;
    }

    public static RateLimitResult unchecked(int limit) {
        return new RateLimitResult(true, 0, limit, 0);
    }
}
