package com.awj.o2c.common;

import org.springframework.http.HttpStatus;

/** 業務エラー。{@link ProblemHandler} が RFC 9457 の problem+json に変換する。 */
public class ApiException extends RuntimeException {
  private final HttpStatus status;
  private final String type;

  public ApiException(HttpStatus status, String type, String detail) {
    super(detail);
    this.status = status;
    this.type = type;
  }

  public HttpStatus status() {
    return status;
  }

  public String type() {
    return type;
  }

  public static ApiException notFound(String what, String key) {
    return new ApiException(
        HttpStatus.NOT_FOUND, "not-found", what + " '" + key + "' was not found");
  }

  public static ApiException conflict(String type, String detail) {
    return new ApiException(HttpStatus.CONFLICT, type, detail);
  }

  public static ApiException unprocessable(String type, String detail) {
    return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, type, detail);
  }

  /** 要求に含まれるコードの参照先が存在しない。 */
  public static ApiException unknownReference(String field, String key) {
    return unprocessable("unknown-reference", "Unknown " + field + " '" + key + "'");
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
