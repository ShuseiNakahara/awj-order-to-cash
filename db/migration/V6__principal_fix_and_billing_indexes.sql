-- =============================================================================
-- V6: Fix empty principal on pooled connections; indexes for billing.
--
-- current_setting('app.principal', true) returns '' (not NULL) once the GUC
-- has been SET LOCAL earlier on the same pooled session. Without NULLIF a
-- transaction that forgot to bind a principal would record '' as the actor.
-- =============================================================================
CREATE OR REPLACE FUNCTION ref.tg_touch_row()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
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

-- Billing run: find shipped, not yet invoiced lines quickly.
CREATE INDEX ix_shipment_posting ON fulfillment.shipment (posting_date) WHERE status IN ('SHIPPED', 'DELIVERED');
CREATE INDEX ix_invoice_line_return_line ON billing.invoice_line (sales_return_line_id);
CREATE INDEX ix_return_customer ON fulfillment.sales_return (customer_id, status);
CREATE INDEX ix_ra_created_at ON ar.receipt_application (created_at);
CREATE INDEX ix_sosh_changed_at ON sales.sales_order_status_history (changed_at);
