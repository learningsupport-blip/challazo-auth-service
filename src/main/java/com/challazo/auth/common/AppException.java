package com.challazo.auth.common;

import org.springframework.http.HttpStatus;

/**
 * A business error to send to the client as
 * {"detail": {"code": "...", "message": "..."}} with the given HTTP status.
 *
 * <pre>throw new AppException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Email is already registered");</pre>
 */
public class AppException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public AppException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
