-- =============================================================================
-- V1: Foundation
--   * Schemas. The first five are those of AdventureWorks (Person,
--     HumanResources, Production, Purchasing, Sales); the others hold the
--     processes AdventureWorks does not model.
--   * Common trigger functions (audit columns / optimistic locking)
--
-- Every deviation from AdventureWorks and its reason: docs/database-design.md.
--
-- Portability rules (see docs/platform-compatibility.md):
--   * PostgreSQL 16 core only. No extensions are required.
--   * No ENUM types: status columns are text + CHECK, so that CDC connectors
--     and lakehouse sinks see plain strings, and values can be added without
--     ALTER TYPE.
--   * PL/pgSQL only for small, deterministic triggers.
-- =============================================================================

CREATE SCHEMA person;
CREATE SCHEMA human_resources;
CREATE SCHEMA production;
CREATE SCHEMA purchasing;
CREATE SCHEMA sales;
CREATE SCHEMA finance;
CREATE SCHEMA fulfillment;
CREATE SCHEMA billing;
CREATE SCHEMA ar;
CREATE SCHEMA integration;

COMMENT ON SCHEMA person          IS 'AdventureWorks Person: people, stores as business entities, addresses, contacts, countries and provinces.';
COMMENT ON SCHEMA human_resources IS 'AdventureWorks HumanResources: employees and departments.';
COMMENT ON SCHEMA production      IS 'AdventureWorks Production: products, cost and list price history, stock locations.';
COMMENT ON SCHEMA purchasing      IS 'AdventureWorks Purchasing: ship methods.';
COMMENT ON SCHEMA sales           IS 'AdventureWorks Sales: customers, territories, currencies, special offers, sales orders (受注); plus dealer price lists (仕切価格) and consumption tax.';
COMMENT ON SCHEMA finance         IS 'Company, fiscal periods and payment terms (締日・支払条件).';
COMMENT ON SCHEMA fulfillment     IS 'Shipments (出荷) and returns (返品). Revenue is recognised at shipment.';
COMMENT ON SCHEMA billing         IS 'Invoices (請求) incl. periodic closing invoices (締め請求) and credit memos (赤伝).';
COMMENT ON SCHEMA ar              IS 'Accounts receivable: receipts (入金) and cash application (消込).';
COMMENT ON SCHEMA integration     IS 'Transactional outbox for event streaming, and API idempotency keys.';

-- -----------------------------------------------------------------------------
-- Audit columns (every mutable business table; AdventureWorks has only ModifiedDate):
--   created_at  timestamptz  processing time of insert (server clock, UTC)
--   created_by  text         principal (OIDC "sub" or service client id)
--   updated_at  timestamptz  processing time of last update  -> CDC / incremental watermark
--   updated_by  text
--   row_version integer      optimistic lock counter, exposed as HTTP ETag
--
-- Shared functions live in public, the counterpart of AdventureWorks' dbo.
-- -----------------------------------------------------------------------------
CREATE FUNCTION public.tg_touch_row()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    -- current_setting returns '' (not NULL) once the GUC has been SET LOCAL
    -- earlier on the same pooled session, hence NULLIF.
    v_principal text := NULLIF(current_setting('app.principal', true), '');
BEGIN
    IF TG_OP = 'INSERT' THEN
        NEW.created_at  := COALESCE(NEW.created_at, clock_timestamp());
        NEW.updated_at  := NEW.created_at;
        NEW.created_by  := COALESCE(NEW.created_by, v_principal, session_user);
        NEW.updated_by  := NEW.created_by;
        NEW.row_version := 1;
    ELSE
        NEW.created_at  := OLD.created_at;
        NEW.created_by  := OLD.created_by;
        NEW.updated_at  := clock_timestamp();
        NEW.updated_by  := COALESCE(v_principal, session_user);
        NEW.row_version := OLD.row_version + 1;
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON FUNCTION public.tg_touch_row() IS
  'Maintains created_*/updated_*/row_version. The API sets the transaction-local GUC app.principal '
  '(SET LOCAL app.principal = <sub>) so that the acting user is recorded on every row and thus in every CDC event.';

-- Adds the audit columns and their trigger to a table.
CREATE FUNCTION public.add_audit(p_table regclass)
RETURNS void
LANGUAGE plpgsql
AS $$
BEGIN
    EXECUTE format(
        'ALTER TABLE %s ADD created_at timestamptz NOT NULL, ADD created_by text NOT NULL, '
        'ADD updated_at timestamptz NOT NULL, ADD updated_by text NOT NULL, ADD row_version integer NOT NULL', p_table);
    EXECUTE format(
        'CREATE TRIGGER trg_touch_row BEFORE INSERT OR UPDATE ON %s '
        'FOR EACH ROW EXECUTE FUNCTION public.tg_touch_row()', p_table);
END;
$$;
