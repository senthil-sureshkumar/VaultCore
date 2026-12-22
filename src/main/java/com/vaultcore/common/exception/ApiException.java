package com.vaultcore.common.exception;

import org.springframework.http.HttpStatus;

/** An expected, client-facing failure (409 email taken, 401 bad credentials, ...). */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
