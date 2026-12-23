-- =============================================================================
-- V5: Fulfillment, billing, receivables and integration
--   AdventureWorks ends at the order (one ShipDate per header). Everything
--   here is new, modelled on typical Japanese mid-market ERP practice and
--   named after the AdventureWorks header / detail pattern.
--
-- Grain (see docs/data-engineering.md for the full matrix):
--   sales_order_detail   one row per ordered product per order
--   shipment_detail      one row per order line per shipment  (partial shipments)
--   invoice_detail       one row per shipment line / return line per invoice
--   receipt_application  one row per (receipt, invoice, application) event; append-only
-- =============================================================================
CREATE SEQUENCE fulfillment.shipment_number_seq;
CREATE SEQUENCE fulfillment.sales_return_number_seq;
CREATE SEQUENCE billing.invoice_number_seq;
CREATE SEQUENCE billing.billing_run_number_seq;
CREATE SEQUENCE ar.receipt_number_seq;

-- ================================================================ shipment
-- Milestone timestamps (picked_at, shipped_at, delivered_at) make this table
-- directly usable as an accumulating snapshot fact.
CREATE TABLE fulfillment.shipment_header (
    shipment_id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_number    text NOT NULL UNIQUE,
    sales_order_id     bigint NOT NULL REFERENCES sales.sales_order_header,
    location_id        bigint NOT NULL REFERENCES production.location,
    ship_to_address_id bigint NOT NULL REFERENCES person.address,
    ship_method_id     bigint REFERENCES purchasing.ship_method,
    tracking_number    text,
    status             text NOT NULL DEFAULT 'PLANNED' CHECK (status IN
                         ('PLANNED', 'PICKED', 'SHIPPED', 'DELIVERED', 'CANCELLED')),
    planned_ship_date  date NOT NULL,
    ship_date          date,          -- business date of goods issue = revenue recognition date (出荷基準)
    posting_date       date,          -- 計上日; differs from ship_date when the period was already closed
    picked_at          timestamptz,
    shipped_at         timestamptz,
    delivered_at       timestamptz,
    CONSTRAINT ck_shipment_shipped CHECK (
        (status IN ('SHIPPED', 'DELIVERED')) = (ship_date IS NOT NULL AND posting_date IS NOT NULL AND shipped_at IS NOT NULL)),
    CONSTRAINT ck_shipment_posting CHECK (posting_date IS NULL OR posting_date >= ship_date)
);
SELECT public.add_audit('fulfillment.shipment_header');
CREATE INDEX ix_shipment_order      ON fulfillment.shipment_header (sales_order_id);
CREATE INDEX ix_shipment_updated_at ON fulfillment.shipment_header (updated_at);
-- billing run: find shipped, not yet invoiced lines quickly
CREATE INDEX ix_shipment_posting ON fulfillment.shipment_header (posting_date) WHERE status IN ('SHIPPED', 'DELIVERED');

CREATE TABLE fulfillment.shipment_detail (
    shipment_detail_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_id           bigint NOT NULL REFERENCES fulfillment.shipment_header,
    line_number           integer NOT NULL CHECK (line_number > 0),
    sales_order_detail_id bigint NOT NULL REFERENCES sales.sales_order_detail,
    product_id            bigint NOT NULL REFERENCES production.product,     -- denormalised for convenience
    quantity              numeric(18,3) NOT NULL CHECK (quantity > 0),
    standard_cost         numeric(18,2) NOT NULL,                     -- standard cost at ship date -> COGS
    UNIQUE (shipment_id, line_number),
    UNIQUE (shipment_id, sales_order_detail_id)
);
SELECT public.add_audit('fulfillment.shipment_detail');
CREATE INDEX ix_shipment_detail_sod ON fulfillment.shipment_detail (sales_order_detail_id);

-- =================================================================== returns
CREATE TABLE fulfillment.sales_return_header (
    sales_return_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    return_number   text NOT NULL UNIQUE,
    customer_id     bigint NOT NULL REFERENCES sales.customer,
    shipment_id     bigint NOT NULL REFERENCES fulfillment.shipment_header,
    reason_code     text NOT NULL CHECK (reason_code IN ('DEFECTIVE', 'DAMAGED_IN_TRANSIT', 'WRONG_ITEM', 'EXCESS_STOCK', 'OTHER')),
    status          text NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED', 'RECEIVED', 'REJECTED', 'CLOSED')),
    requested_date  date NOT NULL,
    received_date   date
);
SELECT public.add_audit('fulfillment.sales_return_header');
CREATE INDEX ix_return_customer ON fulfillment.sales_return_header (customer_id, status);

CREATE TABLE fulfillment.sales_return_detail (
    sales_return_detail_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sales_return_id        bigint NOT NULL REFERENCES fulfillment.sales_return_header,
    line_number            integer NOT NULL CHECK (line_number > 0),
    shipment_detail_id     bigint NOT NULL REFERENCES fulfillment.shipment_detail,
    quantity               numeric(18,3) NOT NULL CHECK (quantity > 0),
    disposition            text CHECK (disposition IN ('RESTOCK', 'SCRAP', 'RETURN_TO_VENDOR')),
    UNIQUE (sales_return_id, line_number)
);
SELECT public.add_audit('fulfillment.sales_return_detail');

-- =================================================================== billing
CREATE TABLE billing.billing_run (
    billing_run_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    run_number     text NOT NULL UNIQUE,
    closing_date   date NOT NULL,                 -- 締日
    closing_day    smallint NOT NULL,             -- which customers (by payment term closing day)
    status         text NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    invoice_count  integer NOT NULL DEFAULT 0,
    started_at     timestamptz NOT NULL DEFAULT clock_timestamp(),
    completed_at   timestamptz
);
SELECT public.add_audit('billing.billing_run');

-- One table for invoices and credit memos (赤伝). Amounts of credit memos are
-- negative, so SUM() over invoices yields net billed revenue.
CREATE TABLE billing.invoice_header (
    invoice_id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_number         text NOT NULL UNIQUE,
    invoice_type           text NOT NULL CHECK (invoice_type IN ('INVOICE', 'CREDIT_MEMO')),
    customer_id            bigint NOT NULL REFERENCES sales.customer,
    bill_to_address_id     bigint NOT NULL REFERENCES person.address,
    billing_run_id         bigint REFERENCES billing.billing_run,      -- NULL for per-shipment invoices
    original_invoice_id    bigint REFERENCES billing.invoice_header,          -- for credit memos
    sales_return_id        bigint REFERENCES fulfillment.sales_return_header,
    billing_period_start   date,
    billing_period_end     date,                                        -- 締日
    invoice_date           date NOT NULL,
    due_date               date NOT NULL,                                       -- 支払期日 (not the 納期 of the order)
    currency_code          char(3) NOT NULL REFERENCES sales.currency,
    currency_rate_id       bigint REFERENCES sales.currency_rate,
    exchange_rate_to_jpy   numeric(18,6) NOT NULL CHECK (exchange_rate_to_jpy > 0),
    sub_total              numeric(18,2) NOT NULL,                      -- excl. tax
    tax_amt                numeric(18,2) NOT NULL,                      -- = sum(invoice_tax_summary.tax_amt)
    total_due              numeric(18,2) NOT NULL,
    -- 請求書の「鏡」: balance brought forward presentation used in Japanese
    -- periodic invoices. Informational; AR balances come from applications.
    previous_billed_amount numeric(18,2),
    received_amount        numeric(18,2),
    carried_forward_amount numeric(18,2),
    status                 text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'ISSUED', 'VOID')),
    issued_at              timestamptz,
    voided_at              timestamptz,
    void_reason            text,
    CONSTRAINT ck_invoice_currency_rate CHECK ((currency_code = 'JPY') = (currency_rate_id IS NULL)),
    CONSTRAINT ck_invoice_total CHECK (total_due = sub_total + tax_amt),
    CONSTRAINT ck_invoice_sign  CHECK (
        (invoice_type = 'INVOICE' AND total_due >= 0) OR (invoice_type = 'CREDIT_MEMO' AND total_due <= 0)),
    CONSTRAINT ck_invoice_issued CHECK ((status = 'DRAFT') = (issued_at IS NULL)),
    CONSTRAINT ck_invoice_period CHECK (billing_period_end IS NULL OR billing_period_start <= billing_period_end)
);
SELECT public.add_audit('billing.invoice_header');
CREATE INDEX ix_invoice_customer   ON billing.invoice_header (customer_id, invoice_date);
CREATE INDEX ix_invoice_updated_at ON billing.invoice_header (updated_at);

CREATE TABLE billing.invoice_detail (
    invoice_detail_id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_id             bigint NOT NULL REFERENCES billing.invoice_header,
    line_number            integer NOT NULL CHECK (line_number > 0),
    source_type            text NOT NULL CHECK (source_type IN ('SHIPMENT', 'RETURN', 'ADJUSTMENT')),
    shipment_detail_id     bigint REFERENCES fulfillment.shipment_detail,
    sales_return_detail_id bigint REFERENCES fulfillment.sales_return_detail,
    product_id             bigint REFERENCES production.product,
    description            text NOT NULL,
    quantity               numeric(18,3) NOT NULL,
    unit_price             numeric(18,4) NOT NULL,
    line_total             numeric(18,2) NOT NULL,        -- excl. tax, signed
    tax_category_code      text NOT NULL REFERENCES sales.tax_category,
    tax_rate               numeric(5,4) NOT NULL,
    UNIQUE (invoice_id, line_number),
    CONSTRAINT ck_invoice_detail_source CHECK (
        (source_type = 'SHIPMENT'   AND shipment_detail_id IS NOT NULL AND sales_return_detail_id IS NULL) OR
        (source_type = 'RETURN'     AND sales_return_detail_id IS NOT NULL AND shipment_detail_id IS NULL) OR
        (source_type = 'ADJUSTMENT' AND shipment_detail_id IS NULL AND sales_return_detail_id IS NULL))
);
SELECT public.add_audit('billing.invoice_detail');
CREATE INDEX ix_invoice_detail_shipment ON billing.invoice_detail (shipment_detail_id);
CREATE INDEX ix_invoice_detail_return ON billing.invoice_detail (sales_return_detail_id);

-- 適格請求書: consumption tax is computed and rounded once per tax rate per
-- invoice, NOT per line. Hence sum(line tax) <> invoice tax is expected, and
-- this table is the authoritative tax amount.
CREATE TABLE billing.invoice_tax_summary (
    invoice_id        bigint NOT NULL REFERENCES billing.invoice_header,
    tax_category_code text   NOT NULL REFERENCES sales.tax_category,
    tax_rate          numeric(5,4) NOT NULL,
    taxable_amount    numeric(18,2) NOT NULL,
    tax_amt           numeric(18,2) NOT NULL,
    PRIMARY KEY (invoice_id, tax_category_code, tax_rate)
);
SELECT public.add_audit('billing.invoice_tax_summary');

-- ======================================================================== AR
CREATE TABLE ar.receipt (
    receipt_id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    receipt_number     text NOT NULL UNIQUE,
    receipt_date       date NOT NULL,                -- 入金日
    payment_method     text NOT NULL CHECK (payment_method IN
                           ('BANK_TRANSFER', 'ELECTRONIC_RECORD', 'CHECK', 'OFFSET')),   -- 振込 / でんさい / 小切手 / 相殺
    bank_account_code  text NOT NULL,
    bank_statement_ref text,                          -- line id of the imported bank statement
    payer_name         text NOT NULL,                 -- 振込名義 as received (half-width kana)
    customer_id        bigint REFERENCES sales.customer,   -- NULL until identified
    currency_code      char(3) NOT NULL REFERENCES sales.currency,
    amount             numeric(18,2) NOT NULL CHECK (amount > 0),
    status             text NOT NULL DEFAULT 'UNIDENTIFIED' CHECK (status IN
                           ('UNIDENTIFIED', 'UNAPPLIED', 'PARTIALLY_APPLIED', 'APPLIED')),
    CONSTRAINT ck_receipt_identified CHECK ((status = 'UNIDENTIFIED') = (customer_id IS NULL))
);
SELECT public.add_audit('ar.receipt');
CREATE INDEX ix_receipt_customer   ON ar.receipt (customer_id, receipt_date);
CREATE INDEX ix_receipt_updated_at ON ar.receipt (updated_at);

-- 振込名義 (payer name as it appears on bank statements, half-width kana).
-- Receipts are matched to customers through these aliases; unmatched names
-- are a realistic source of "unidentified cash".
CREATE TABLE ar.customer_payer_alias (
    customer_id bigint NOT NULL REFERENCES sales.customer,
    payer_name  text   NOT NULL,
    PRIMARY KEY (customer_id, payer_name)
);
SELECT public.add_audit('ar.customer_payer_alias');
CREATE INDEX ix_payer_alias_name ON ar.customer_payer_alias (payer_name);

-- 消込. Append-only: a mistaken application is reversed by a new row with the
-- negated amount pointing at the original (reverses_application_id). Never
-- UPDATE or DELETE. This yields a clean event stream for AR balance facts.
--
-- application_type
--   INVOICE    cash from the receipt applied to an invoice
--   BANK_FEE   振込手数料 deducted by the customer; reduces the invoice balance
--              without cash (receipt_id still set to tie it to the payment)
--   WRITE_OFF  small differences / bad debt
--   CREDIT_MEMO  赤伝の相殺: customers usually pay "invoice minus credit memo" in
--              one transfer. Stored with the credit memo's sign (-), so that per
--              document open_amount = total_due - sum(applied_amount) holds, and
--              per receipt sum(INVOICE, ON_ACCOUNT, CREDIT_MEMO) = cash applied
--   ON_ACCOUNT cash kept as customer credit (前受金/仮受金), no invoice
CREATE TABLE ar.receipt_application (
    receipt_application_id  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    receipt_id              bigint NOT NULL REFERENCES ar.receipt,
    invoice_id              bigint REFERENCES billing.invoice_header,
    application_type        text NOT NULL CHECK (application_type IN
                               ('INVOICE', 'CREDIT_MEMO', 'BANK_FEE', 'WRITE_OFF', 'ON_ACCOUNT')),
    applied_amount          numeric(18,2) NOT NULL CHECK (applied_amount <> 0),
    applied_date            date NOT NULL,
    reverses_application_id bigint UNIQUE REFERENCES ar.receipt_application,
    created_at              timestamptz NOT NULL DEFAULT clock_timestamp(),
    created_by              text NOT NULL,
    CONSTRAINT ck_ra_invoice CHECK ((application_type = 'ON_ACCOUNT') = (invoice_id IS NULL)),
    CONSTRAINT ck_ra_sign    CHECK (
        (reverses_application_id IS NULL)
        = (CASE WHEN application_type = 'CREDIT_MEMO' THEN applied_amount < 0 ELSE applied_amount > 0 END))
);
CREATE INDEX ix_ra_receipt ON ar.receipt_application (receipt_id);
CREATE INDEX ix_ra_invoice ON ar.receipt_application (invoice_id);
CREATE INDEX ix_ra_created_at ON ar.receipt_application (created_at);
COMMENT ON COLUMN ar.receipt_application.applied_amount IS
    'Signed like the document it settles: positive for invoices, negative for credit memos; reversals carry the opposite sign';

CREATE FUNCTION ar.tg_receipt_application_immutable()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'ar.receipt_application is append-only; post a reversal instead'
        USING ERRCODE = 'restrict_violation';
END;
$$;
CREATE TRIGGER trg_receipt_application_immutable
    BEFORE UPDATE OR DELETE ON ar.receipt_application
    FOR EACH ROW EXECUTE FUNCTION ar.tg_receipt_application_immutable();

-- ------------------------------------------------------------------ views
-- Open items for AR aging (売掛金残高). Used by the API; downstream should
-- rebuild this from the base tables rather than extract the view.
CREATE VIEW ar.v_invoice_open_item AS
SELECT i.invoice_id,
       i.invoice_number,
       i.invoice_type,
       i.customer_id,
       i.invoice_date,
       i.due_date,
       i.currency_code,
       i.total_due,
       COALESCE(sum(a.applied_amount), 0)                       AS settled_amount,
       i.total_due - COALESCE(sum(a.applied_amount), 0)      AS open_amount
FROM billing.invoice_header i
LEFT JOIN ar.receipt_application a ON a.invoice_id = i.invoice_id
WHERE i.status = 'ISSUED'
GROUP BY i.invoice_id;

-- ============================================================= integration
-- Two ingestion paths are available to downstream pipelines:
--   1. Row-level CDC of all business tables  -> "what changed in the DB"
--   2. Outbox domain events                  -> "what happened in the business"
-- They complement each other; see docs/data-engineering.md.
CREATE TABLE integration.outbox_event (
    event_id       uuid        PRIMARY KEY DEFAULT gen_random_uuid(),  -- core function since PG13
    aggregate_type text        NOT NULL,      -- e.g. SalesOrder; becomes the Kafka topic suffix
    aggregate_id   text        NOT NULL,      -- business key, e.g. SO-202612-000123; becomes the message key
    event_type     text        NOT NULL,      -- e.g. SalesOrderConfirmed
    event_version  smallint    NOT NULL DEFAULT 1,   -- schema version of payload
    occurred_at    timestamptz NOT NULL DEFAULT clock_timestamp(),  -- processing time
    business_date  date,                                            -- event time (business date)
    principal      text        NOT NULL,      -- who caused it (OIDC sub / client id)
    trace_id       text,                      -- W3C traceparent trace-id, ties event to API request
    payload        jsonb       NOT NULL
);
CREATE INDEX ix_outbox_occurred_at ON integration.outbox_event (occurred_at);

COMMENT ON TABLE integration.outbox_event IS
  'Transactional outbox. Rows may be deleted by a retention job after they are captured by CDC; '
  'consumers must not rely on the table as a durable log.';

CREATE TABLE integration.idempotency_key (
    idempotency_key text        NOT NULL,
    principal       text        NOT NULL,
    request_method  text        NOT NULL,
    request_path    text        NOT NULL,
    request_hash    text        NOT NULL,      -- SHA-256 of canonical request body
    response_status smallint,
    response_body   jsonb,
    created_at      timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at      timestamptz NOT NULL DEFAULT clock_timestamp() + interval '24 hours',
    PRIMARY KEY (principal, idempotency_key)
);
CREATE INDEX ix_idempotency_expires ON integration.idempotency_key (expires_at);
