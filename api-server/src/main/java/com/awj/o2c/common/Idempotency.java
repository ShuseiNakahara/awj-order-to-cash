package com.awj.o2c.common;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Idempotency-Key handling for creating POSTs. The key row is inserted in the
 * same transaction as the business change: a concurrent duplicate blocks on
 * the primary key until the first commits, then replays its response. If the
 * business change fails, the key row rolls back too and the client may retry.
 */
@Component
public class Idempotency {
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;
    private final Tx tx;

    public Idempotency(JdbcClient jdbc, ObjectMapper mapper, Tx tx) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.tx = tx;
    }

    public record Created<T>(T body, String location, Long rowVersion) {}

    public <T> ResponseEntity<Object> create(String key, String method, String path, Object request,
                                             HttpStatus status, Supplier<Created<T>> action) {
        if (key == null || !key.matches("^[0-9a-fA-F-]{36}$")) {
            throw ApiException.badRequest("Idempotency-Key must be a UUID");
        }
        String principal = CurrentPrincipal.get().name();
        String hash = sha256(mapper.writeValueAsString(request));
        return tx.run(() -> {
            int inserted = jdbc.sql("""
                    INSERT INTO integration.idempotency_key (idempotency_key, principal, request_method, request_path, request_hash)
                    VALUES (:k, :p, :m, :path, :h) ON CONFLICT DO NOTHING
                    """)
                .param("k", key).param("p", principal).param("m", method).param("path", path).param("h", hash)
                .update();
            if (inserted == 0) {
                return replay(key, principal, method, path, hash);
            }
            Created<T> created = action.get();
            String json = mapper.writeValueAsString(created.body());
            jdbc.sql("""
                    UPDATE integration.idempotency_key SET response_status = :s, response_body = CAST(:b AS jsonb)
                    WHERE idempotency_key = :k AND principal = :p
                    """)
                .param("s", status.value()).param("b", json).param("k", key).param("p", principal).update();
            ResponseEntity.BodyBuilder rb = ResponseEntity.status(status);
            if (created.location() != null) rb.location(URI.create(created.location()));
            if (created.rowVersion() != null) rb.eTag(ETags.of(created.rowVersion()));
            return rb.body(created.body());
        });
    }

    private ResponseEntity<Object> replay(String key, String principal, String method, String path, String hash) {
        record Stored(String method, String path, String hash, Integer status, String body) {}
        Optional<Stored> stored = jdbc.sql("""
                SELECT request_method, request_path, request_hash, response_status, response_body::text
                FROM integration.idempotency_key WHERE idempotency_key = :k AND principal = :p
                """)
            .param("k", key).param("p", principal)
            .query((rs, i) -> new Stored(rs.getString(1), rs.getString(2), rs.getString(3),
                (Integer) rs.getObject(4), rs.getString(5)))
            .optional();
        Stored s = stored.orElseThrow(() -> ApiException.conflict("idempotency", "Idempotency-Key is being processed"));
        if (!s.method().equals(method) || !s.path().equals(path) || !s.hash().equals(hash)) {
            throw ApiException.unprocessable("idempotency-key-reused",
                "Idempotency-Key was already used with a different request");
        }
        JsonNode body = mapper.readTree(s.body());
        return ResponseEntity.status(s.status()).header("Idempotent-Replayed", "true").body(body);
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static <T, R> Function<T, R> noop() { return t -> null; }
}
