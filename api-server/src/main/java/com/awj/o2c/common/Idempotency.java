package com.awj.o2c.common;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * リソースを作成する POST などの Idempotency-Key を処理する。キーの行は、業務データの変更と同じトランザクションで追加する。
 * 同じキーの要求が並行して届くと、先の要求がコミットするまで主キーで待機し、その応答を再送する。業務データの変更が失敗するとキーの行もロールバックされるため、クライアントは再試行できる。
 */
@Component
public class Idempotency {
  private final IdempotencyKeyRepository keys;
  private final ObjectMapper mapper;

  public Idempotency(IdempotencyKeyRepository keys, ObjectMapper mapper) {
    this.keys = keys;
    this.mapper = mapper;
  }

  /**
   * 操作の結果。
   *
   * @param name 作成したリソースの名前。Location ヘッダーに使用する。リソースを作成しない操作では null
   * @param rowVersion ETag を返さないリソースでは null
   */
  public record Created<T>(T body, String name, Integer rowVersion) {}

  @Transactional
  public <T> ResponseEntity<Object> create(
      String key,
      String method,
      String path,
      Object request,
      HttpStatus status,
      Supplier<Created<T>> action) {
    if (key == null || !key.matches("^[0-9a-fA-F-]{36}$")) {
      throw ApiException.badRequest("Idempotency-Key must be a UUID");
    }
    String principal = CurrentPrincipal.get().name();
    String hash = sha256(mapper.writeValueAsString(request));
    if (keys.insertIfAbsent(principal, key, method, path, hash) == 0) {
      return replay(stored(principal, key), method, path, hash);
    }
    Created<T> created = action.get();
    stored(principal, key).complete(status.value(), mapper.writeValueAsString(created.body()));
    ResponseEntity.BodyBuilder response = ResponseEntity.status(status);
    if (created.name() != null) response.location(URI.create("/api/v1/" + created.name()));
    if (created.rowVersion() != null) response.eTag(ETags.of(created.rowVersion()));
    return response.body(created.body());
  }

  private IdempotencyKey stored(String principal, String key) {
    return keys.findById(new IdempotencyKey.Key(principal, key))
        .orElseThrow(
            () -> ApiException.conflict("idempotency", "Idempotency-Key is being processed"));
  }

  private ResponseEntity<Object> replay(
      IdempotencyKey stored, String method, String path, String hash) {
    if (!stored.matches(method, path, hash)) {
      throw ApiException.unprocessable(
          "idempotency-key-reused", "Idempotency-Key was already used with a different request");
    }
    return ResponseEntity.status(stored.getResponseStatus())
        .header("Idempotent-Replayed", "true")
        .body(mapper.readTree(stored.getResponseBody()));
  }

  static String sha256(String s) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
