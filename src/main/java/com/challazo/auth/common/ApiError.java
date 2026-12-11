package com.challazo.auth.common;

/**
 * Error body shared with challazo-backend:
 * {"detail": {"code": "...", "message": "..."}}.
 */
public record ApiError(Detail detail) {

    public record Detail(String code, String message) {
    }

    public static ApiError of(String code, String message) {
        return new ApiError(new Detail(code, message));
    }
}
