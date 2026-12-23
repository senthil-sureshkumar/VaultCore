package com.vaultcore.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 429 Too Many Requests. Extends ApiException on purpose: services that use
 * noRollbackFor = ApiException.class then still commit their audit row.
 */
public class RateLimitExceededException extends ApiException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "Too many requests, please retry later");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
