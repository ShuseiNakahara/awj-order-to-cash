-- =============================================================================
-- 自己管理の PostgreSQL (docker-compose / RDS / Cloud SQL など) 向けの CDC の設定。
-- マネージドプラットフォーム (Databricks Lakebase、Snowflake Postgres、Aurora など) では、
-- パブリケーションとレプリケーションロールを作成できる利用者が異なる。
-- そのため、意図的に db/migration に含めていない。マイグレーションの後に、特権ユーザーで実行する。
--
-- 前提条件 (サーバー): wal_level = logical
-- パスワードは psql の変数で渡し、コミットしない:
--   psql -v cdc_password="$CDC_PASSWORD" -f db/cdc/01_logical_replication.sql
-- =============================================================================

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'o2c_cdc') THEN
        CREATE ROLE o2c_cdc WITH LOGIN REPLICATION;
    END IF;
END $$;
ALTER ROLE o2c_cdc WITH PASSWORD :'cdc_password';

GRANT USAGE ON SCHEMA
person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_cdc;
GRANT SELECT ON ALL TABLES IN SCHEMA
person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_cdc;

-- 伝票以外のテーブルでは、変更前の行全体を出力する。ストリームの利用者は、変更された属性を
-- 正確に特定できる (SCD2 の変更検出に使用できる)。その分 WAL の量は増えるが、
-- 対象のテーブルは小さいため、FULL でも問題にならない。
-- 伝票のレプリカアイデンティティは、既定値 (主キー) のままにする。
DO $$
DECLARE r record;
BEGIN
    FOR r IN SELECT schemaname, tablename FROM pg_tables
             WHERE schemaname IN ('person', 'human_resources', 'production', 'purchasing', 'sales', 'finance')
               AND tablename NOT LIKE 'sales\_order\_%'
                OR (schemaname, tablename) = ('ar', 'customer_payer_alias') LOOP
        EXECUTE format('ALTER TABLE %I.%I REPLICA IDENTITY FULL', r.schemaname, r.tablename);
    END LOOP;
END $$;

-- すべての業務テーブルの行単位の CDC。以降のマイグレーションでこれらのスキーマに作成した
-- テーブルも、自動的に対象になる (PG15 以降の FOR TABLES IN SCHEMA)。
DROP PUBLICATION IF EXISTS o2c_pub;
CREATE PUBLICATION o2c_pub
FOR TABLES IN SCHEMA person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar
WITH (publish = 'insert, update, delete, truncate');

-- outbox によるドメインイベント (追加だけを対象とする)。
DROP PUBLICATION IF EXISTS o2c_outbox_pub;
CREATE PUBLICATION o2c_outbox_pub
FOR TABLE integration.outbox_event
WITH (publish = 'insert');
