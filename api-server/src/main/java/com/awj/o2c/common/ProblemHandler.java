package com.awj.o2c.common;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** すべてのエラーを application/problem+json (RFC 9457) に変換する。SQL とスタックトレースは返さない。 */
@RestControllerAdvice
@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
public class ProblemHandler {
  private static final Logger log = LoggerFactory.getLogger(ProblemHandler.class);
  private static final String TYPE_BASE = "https://api.awj.example/problems/";

  private ResponseEntity<ProblemDetail> problem(
      HttpStatus status, String type, String detail, HttpServletRequest req) {
    ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
    pd.setType(URI.create(TYPE_BASE + type));
    pd.setTitle(status.getReasonPhrase());
    pd.setInstance(URI.create(req.getRequestURI()));
    return ResponseEntity.status(status).body(pd);
  }

  @ExceptionHandler(ApiException.class)
  ResponseEntity<ProblemDetail> api(ApiException e, HttpServletRequest req) {
    return problem(e.status(), e.type(), e.getMessage(), req);
  }

  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<ProblemDetail> denied(AccessDeniedException e, HttpServletRequest req) {
    return problem(
        HttpStatus.FORBIDDEN,
        "forbidden",
        "The token lacks the scope or role required for this operation",
        req);
  }

  @ExceptionHandler(MissingRequestHeaderException.class)
  ResponseEntity<ProblemDetail> missingHeader(
      MissingRequestHeaderException e, HttpServletRequest req) {
    if ("If-Match".equalsIgnoreCase(e.getHeaderName())) {
      return problem(
          HttpStatus.PRECONDITION_REQUIRED,
          "precondition-required",
          "If-Match with the current ETag is required for this operation",
          req);
    }
    return problem(
        HttpStatus.BAD_REQUEST, "bad-request", "Missing header " + e.getHeaderName(), req);
  }

  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class
  })
  ResponseEntity<ProblemDetail> unreadable(Exception e, HttpServletRequest req) {
    return problem(HttpStatus.BAD_REQUEST, "bad-request", "Malformed request", req);
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<ProblemDetail> invalid(MethodArgumentNotValidException e, HttpServletRequest req) {
    ResponseEntity<ProblemDetail> r =
        problem(HttpStatus.BAD_REQUEST, "validation", "Request validation failed", req);
    List<Map<String, String>> errors =
        e.getBindingResult().getFieldErrors().stream()
            .map(f ->
                Map.of(
                    "pointer",
                    "/" + f.getField().replace('.', '/'),
                    "detail",
                    String.valueOf(f.getDefaultMessage())))
            .toList();
    r.getBody().setProperty("errors", errors);
    return r;
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<ProblemDetail> integrity(
      DataIntegrityViolationException e, HttpServletRequest req) {
    String state = sqlState(e);
    String constraint = constraintName(e);
    log.info("integrity violation sqlstate={} constraint={}", state, constraint);
    if ("23505".equals(state)) {
      return problem(
          HttpStatus.CONFLICT, "duplicate", "Duplicate value violates " + constraint, req);
    }
    return problem(
        HttpStatus.UNPROCESSABLE_CONTENT,
        "constraint-violation",
        "The request violates a business rule (" + constraint + ")",
        req);
  }

  /** 版数を照合した後に、別の要求が同じ行を更新した。 */
  @ExceptionHandler(OptimisticLockingFailureException.class)
  ResponseEntity<ProblemDetail> staleVersion(
      OptimisticLockingFailureException e, HttpServletRequest req) {
    if (req.getHeader("If-Match") == null) return transientError(e, req);
    return problem(
        HttpStatus.PRECONDITION_FAILED,
        "precondition-failed",
        "The resource was modified concurrently",
        req);
  }

  @ExceptionHandler(TransientDataAccessException.class)
  ResponseEntity<ProblemDetail> transientError(
      TransientDataAccessException e, HttpServletRequest req) {
    return problem(
        HttpStatus.SERVICE_UNAVAILABLE, "retry", "Temporary conflict, retry the request", req);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest req) {
    // 必須のクエリ引数がない場合など、Spring がステータスを決めたエラー
    if (e instanceof ErrorResponse error) {
      HttpStatus status = HttpStatus.valueOf(error.getStatusCode().value());
      String type = status.getReasonPhrase().toLowerCase(Locale.ROOT).replace(' ', '-');
      return problem(status, type, error.getBody().getDetail(), req);
    }
    log.error("unhandled error on {} {}", req.getMethod(), req.getRequestURI(), e);
    return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal", "Unexpected error", req);
  }

  private static String sqlState(Throwable t) {
    for (Throwable c = t; c != null; c = c.getCause()) {
      if (c instanceof SQLException s && s.getSQLState() != null) return s.getSQLState();
    }
    return null;
  }

  private static String constraintName(Throwable t) {
    for (Throwable c = t; c != null; c = c.getCause()) {
      if (c instanceof org.postgresql.util.PSQLException p && p.getServerErrorMessage() != null) {
        String n = p.getServerErrorMessage().getConstraint();
        if (n != null) return n;
        String m = p.getServerErrorMessage().getMessage();
        if (m != null) return m;
      }
    }
    return "a database constraint";
  }
}
