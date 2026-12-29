package com.awj.o2c.common;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 冪等キーと、その要求に対する応答。 */
@Entity
@IdClass(IdempotencyKey.Key.class)
@Table(schema = "integration")
public class IdempotencyKey {
  public record Key(String principal, String idempotencyKey) {}

  @Id private String principal;
  @Id private String idempotencyKey;
  private String requestMethod;
  private String requestPath;
  private String requestHash;
  private Integer responseStatus;

  @JdbcTypeCode(SqlTypes.JSON)
  private String responseBody;

  protected IdempotencyKey() {}

  void complete(int status, String body) {
    responseStatus = status;
    responseBody = body;
  }

  boolean matches(String method, String path, String hash) {
    return requestMethod.equals(method) && requestPath.equals(path) && requestHash.equals(hash);
  }

  int getResponseStatus() {
    return responseStatus;
  }

  String getResponseBody() {
    return responseBody;
  }
}
