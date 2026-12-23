-- =============================================================================
-- Application and read-only roles (least privilege). Run after migrations as
-- the schema owner. Passwords come from psql variables:
--   psql -v app_password=... -v readonly_password=... -f db/roles/01_app_roles.sql
-- =============================================================================
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'o2c_app') THEN
        CREATE ROLE o2c_app LOGIN;
    END IF;
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'o2c_readonly') THEN
        CREATE ROLE o2c_readonly LOGIN;
    END IF;
END $$;
ALTER ROLE o2c_app      WITH PASSWORD :'app_password';
ALTER ROLE o2c_readonly WITH PASSWORD :'readonly_password';

GRANT USAGE ON SCHEMA person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_app, o2c_readonly;

-- API: DML only, no DDL, no TRUNCATE.
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_app;

-- Append-only tables: defence in depth on top of the triggers.
REVOKE UPDATE, DELETE ON ar.receipt_application, sales.sales_order_status_history FROM o2c_app;
-- Business documents are never physically deleted (draft order lines excepted).
REVOKE DELETE ON sales.sales_order_header, fulfillment.shipment_header, fulfillment.shipment_detail,
                 fulfillment.sales_return_header, fulfillment.sales_return_detail,
                 billing.invoice_header, billing.invoice_detail, billing.invoice_tax_summary,
                 billing.billing_run, ar.receipt FROM o2c_app;

GRANT SELECT ON ALL TABLES IN SCHEMA person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar TO o2c_readonly;
