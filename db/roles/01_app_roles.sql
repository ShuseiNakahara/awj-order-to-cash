-- =============================================================================
-- アプリケーション用と読み取り専用のロール (最小権限)。マイグレーションの後に、
-- スキーマの所有者として実行する。パスワードは psql の変数で渡す:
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
ALTER ROLE o2c_app WITH PASSWORD :'app_password';
ALTER ROLE o2c_readonly WITH PASSWORD :'readonly_password';

GRANT USAGE ON SCHEMA
person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration
TO o2c_app, o2c_readonly;

-- API: DML だけを許可し、DDL と TRUNCATE は許可しない。
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA
person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA
person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_app;

-- 追加専用のテーブル: トリガーに加えて、権限でも変更を防ぐ。
REVOKE UPDATE, DELETE ON ar.receipt_application, sales.sales_order_status_history FROM o2c_app;
-- 業務の伝票は物理削除しない (下書きの受注の明細を除く)。
REVOKE DELETE ON sales.sales_order_header, fulfillment.shipment_header, fulfillment.shipment_detail,
fulfillment.sales_return_header, fulfillment.sales_return_detail,
billing.invoice_header, billing.invoice_detail, billing.invoice_tax_summary,
billing.billing_run, ar.receipt FROM o2c_app;

GRANT SELECT ON ALL TABLES IN SCHEMA
person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar TO o2c_readonly;
