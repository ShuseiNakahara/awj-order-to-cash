-- =============================================================================
-- V5: Integration
--   * Transactional outbox: domain events written in the same transaction as
--     the state change. Debezium's Outbox Event Router (or any logical
--     replication consumer) turns these rows into Kafka / stream messages.
--   * API idempotency keys (Idempotency-Key header) for safe retries.
--
-- Two ingestion paths are therefore available to downstream pipelines:
--   1. Row-level CDC of all business tables  -> "what changed in the DB"
--   2. Outbox domain events                  -> "what happened in the business"
-- They complement each other; see docs/03-data-engineering.md.
-- =============================================================================

CREATE TABLE integration.outbox_event (
    event_id        uuid        PRIMARY KEY DEFAULT gen_random_uuid(),  -- core function since PG13
    aggregate_type  text        NOT NULL,      -- e.g. SalesOrder; becomes the Kafka topic suffix
    aggregate_id    text        NOT NULL,      -- business key, e.g. SO-202612-000123; becomes the message key
    event_type      text        NOT NULL,      -- e.g. SalesOrderConfirmed
    event_version   smallint    NOT NULL DEFAULT 1,   -- schema version of payload
    occurred_at     timestamptz NOT NULL DEFAULT clock_timestamp(),  -- processing time
    business_date   date,                                            -- event time (business date)
    principal       text        NOT NULL,      -- who caused it (OIDC sub / client id)
    trace_id        text,                      -- W3C traceparent trace-id, ties event to API request
    payload         jsonb       NOT NULL
);
CREATE INDEX ix_outbox_occurred_at ON integration.outbox_event (occurred_at);

COMMENT ON TABLE integration.outbox_event IS
  'Transactional outbox. Rows may be deleted by a retention job after they are captured by CDC; '
  'consumers must not rely on the table as a durable log.';

CREATE TABLE integration.idempotency_key (
    idempotency_key  text        NOT NULL,
    principal        text        NOT NULL,
    request_method   text        NOT NULL,
    request_path     text        NOT NULL,
    request_hash     text        NOT NULL,      -- SHA-256 of canonical request body
    response_status  smallint,
    response_body    jsonb,
    created_at       timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at       timestamptz NOT NULL DEFAULT clock_timestamp() + interval '24 hours',
    PRIMARY KEY (principal, idempotency_key)
);
CREATE INDEX ix_idempotency_expires ON integration.idempotency_key (expires_at);
