package com.awj.o2c.common;

import org.springframework.http.HttpStatus;

/** Business error rendered as RFC 9457 problem+json by {@link ProblemHandler}. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String type;

    public ApiException(HttpStatus status, String type, String detail) {
        super(detail);
        this.status = status;
        this.type = type;
    }

    public HttpStatus status() { return status; }
    public String type() { return type; }

    public static ApiException notFound(String what, String key) {
        return new ApiException(HttpStatus.NOT_FOUND, "not-found", what + " '" + key + "' was not found");
    }
    public static ApiException conflict(String type, String detail) {
        return new ApiException(HttpStatus.CONFLICT, type, detail);
    }
    public static ApiException unprocessable(String type, String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, type, detail);
    }
    public static ApiException badRequest(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "bad-request", detail);
    }
    public static ApiException forbidden(String detail) {
        return new ApiException(HttpStatus.FORBIDDEN, "forbidden", detail);
    }
    public static ApiException preconditionFailed(String detail) {
        return new ApiException(HttpStatus.PRECONDITION_FAILED, "precondition-failed", detail);
    }
    public static ApiException invalidState(String detail) {
        return conflict("invalid-state", detail);
    }
}
