-- =============================================================================
-- CDC setup for self-managed PostgreSQL (docker-compose / RDS / Cloud SQL ...).
-- Kept OUT of db/migration on purpose: managed platforms (Databricks Lakebase,
-- Snowflake Postgres, Aurora ...) differ in who may create publications and
-- replication roles. Run as a privileged user after migrations.
--
-- Prerequisite (server): wal_level = logical
-- Password is supplied by psql variable, never committed:
--   psql -v cdc_password="$CDC_PASSWORD" -f db/cdc/01_logical_replication.sql
-- =============================================================================

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'o2c_cdc') THEN
        CREATE ROLE o2c_cdc WITH LOGIN REPLICATION;
    END IF;
END $$;
ALTER ROLE o2c_cdc WITH PASSWORD :'cdc_password';

GRANT USAGE ON SCHEMA person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_cdc;
GRANT SELECT ON ALL TABLES IN SCHEMA person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar, integration TO o2c_cdc;

-- Before-images for everything except the documents: lets the stream consumer
-- see exactly which attributes changed (useful for SCD2 change detection) at
-- the cost of WAL volume. These tables are small, so FULL is affordable.
-- Documents keep the default (primary key) replica identity.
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

-- Row-level CDC of all business tables. Tables created by later migrations in
-- these schemas are included automatically (PG15+ FOR TABLES IN SCHEMA).
DROP PUBLICATION IF EXISTS o2c_pub;
CREATE PUBLICATION o2c_pub
    FOR TABLES IN SCHEMA person, human_resources, production, purchasing, sales, finance, fulfillment, billing, ar
    WITH (publish = 'insert, update, delete, truncate');

-- Domain events via the transactional outbox (inserts only).
DROP PUBLICATION IF EXISTS o2c_outbox_pub;
CREATE PUBLICATION o2c_outbox_pub
    FOR TABLE integration.outbox_event
    WITH (publish = 'insert');
