-- =============================================================================
-- V1: Foundation
--   * Domain schemas
--   * Common trigger functions (audit columns / optimistic locking)
--
-- Portability rules (see docs/05-platform-compatibility.md):
--   * PostgreSQL 16 core only. No extensions are required.
--   * No ENUM types: status columns are text + CHECK, so that CDC connectors
--     and lakehouse sinks see plain strings, and values can be added without
--     ALTER TYPE.
--   * PL/pgSQL only for small, deterministic triggers.
-- =============================================================================

CREATE SCHEMA IF NOT EXISTS ref;          -- reference data (currency, tax, calendar ...)
CREATE SCHEMA IF NOT EXISTS mdm;          -- master data (customer, product, price ...)
CREATE SCHEMA IF NOT EXISTS sales;        -- sales orders
CREATE SCHEMA IF NOT EXISTS fulfillment;  -- shipments, returns
CREATE SCHEMA IF NOT EXISTS billing;      -- invoices, credit memos
CREATE SCHEMA IF NOT EXISTS ar;           -- receipts and cash application
CREATE SCHEMA IF NOT EXISTS integration;  -- transactional outbox, idempotency

COMMENT ON SCHEMA ref         IS 'Reference data: slowly changing code lists maintained by administrators.';
COMMENT ON SCHEMA mdm         IS 'Master data. Overwritten in place (Type 1 in source); history must be captured downstream via CDC.';
COMMENT ON SCHEMA sales       IS 'Order capture (受注).';
COMMENT ON SCHEMA fulfillment IS 'Shipments (出荷) and returns (返品). Revenue is recognised at shipment.';
COMMENT ON SCHEMA billing     IS 'Invoices (請求) incl. periodic closing invoices (締め請求) and credit memos (赤伝).';
COMMENT ON SCHEMA ar          IS 'Accounts receivable: receipts (入金) and cash application (消込).';
COMMENT ON SCHEMA integration IS 'Transactional outbox for event streaming, and API idempotency keys.';

-- -----------------------------------------------------------------------------
-- Audit columns convention (every mutable business table):
--   created_at  timestamptz  processing time of insert (server clock, UTC)
--   created_by  text         principal (OIDC "sub" or service client id)
--   updated_at  timestamptz  processing time of last update  -> CDC / incremental watermark
--   updated_by  text
--   row_version integer      optimistic lock counter, exposed as HTTP ETag
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION ref.tg_touch_row()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        NEW.created_at  := COALESCE(NEW.created_at, clock_timestamp());
        NEW.updated_at  := NEW.created_at;
        NEW.created_by  := COALESCE(NEW.created_by, current_setting('app.principal', true), session_user);
        NEW.updated_by  := NEW.created_by;
        NEW.row_version := 1;
    ELSE
        -- immutable on update
        NEW.created_at  := OLD.created_at;
        NEW.created_by  := OLD.created_by;
        NEW.updated_at  := clock_timestamp();
        NEW.updated_by  := COALESCE(current_setting('app.principal', true), NEW.updated_by, session_user);
        NEW.row_version := OLD.row_version + 1;
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON FUNCTION ref.tg_touch_row() IS
  'Maintains created_*/updated_*/row_version. The API sets the transaction-local GUC app.principal '
  '(SET LOCAL app.principal = <sub>) so that the acting user is recorded on every row and thus in every CDC event.';

-- Helper to attach the trigger in later migrations.
CREATE OR REPLACE FUNCTION ref.attach_touch_trigger(p_table regclass)
RETURNS void
LANGUAGE plpgsql
AS $$
BEGIN
    EXECUTE format(
        'CREATE TRIGGER trg_touch_row BEFORE INSERT OR UPDATE ON %s '
        'FOR EACH ROW EXECUTE FUNCTION ref.tg_touch_row()', p_table);
END;
$$;
