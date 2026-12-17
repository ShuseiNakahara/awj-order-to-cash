-- =============================================================================
-- V4: Order-to-Cash transactions
--   Lineage from AdventureWorks:
--     Sales.SalesOrderHeader  -> sales.sales_order
--     Sales.SalesOrderDetail  -> sales.sales_order_line
--     (AW has no shipment / invoice / receipt entities; those are new, modelled
--      on typical Japanese mid-market ERP practice.)
--
-- Grain and keys (see docs/03-data-engineering.md for the full matrix):
--   sales_order_line     one row per ordered product per order
--   shipment_line        one row per order line per shipment  (partial shipments)
--   invoice_line         one row per shipment line / return line per invoice
--   receipt_application  one row per (receipt, invoice, application) event; append-only
-- =============================================================================

-- Document number sequences. Numbers are composed by the API, e.g.
-- SO-202612-000123. They are not gapless (gaps are a realistic DQ finding).
CREATE SEQUENCE sales.sales_order_number_seq;
CREATE SEQUENCE fulfillment.shipment_number_seq;
CREATE SEQUENCE fulfillment.sales_return_number_seq;
CREATE SEQUENCE billing.invoice_number_seq;
CREATE SEQUENCE billing.billing_run_number_seq;
CREATE SEQUENCE ar.receipt_number_seq;

-- ============================================================== sales order
CREATE TABLE sales.sales_order (
    sales_order_id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_number             text NOT NULL UNIQUE,
    customer_id              bigint NOT NULL REFERENCES mdm.customer,
    bill_to_site_id          bigint NOT NULL REFERENCES mdm.customer_site,
    ship_to_site_id          bigint NOT NULL REFERENCES mdm.customer_site,
    -- snapshots taken at order time; they intentionally diverge from the
    -- customer master after a territory realignment or term change
    sales_territory_id       bigint NOT NULL REFERENCES mdm.sales_territory,
    sales_rep_id             bigint REFERENCES mdm.employee,
    price_list_id            bigint NOT NULL REFERENCES mdm.price_list,
    payment_term_code        text   NOT NULL REFERENCES ref.payment_term,
    currency_code            char(3) NOT NULL REFERENCES ref.currency,
    exchange_rate_to_jpy     numeric(18,6) NOT NULL CHECK (exchange_rate_to_jpy > 0),
    order_channel            text NOT NULL CHECK (order_channel IN ('EDI', 'WEB', 'SALES_REP', 'EMAIL_FAX')),
    customer_po_number       text,                     -- 先方注文番号
    order_date               date NOT NULL,            -- business (event) date, Asia/Tokyo
    requested_delivery_date  date,
    promised_delivery_date   date,
    status                   text NOT NULL DEFAULT 'DRAFT' CHECK (status IN
                               ('DRAFT', 'CREDIT_HOLD', 'CONFIRMED', 'PARTIALLY_SHIPPED',
                                'SHIPPED', 'CLOSED', 'CANCELLED')),
    cancel_reason_code       text CHECK (cancel_reason_code IN
                               ('CUSTOMER_REQUEST', 'CREDIT_REJECTED', 'OUT_OF_STOCK', 'DUPLICATE', 'PRICE_DISPUTE', 'OTHER')),
    -- header totals are denormalised from the lines (as in AW). Keeping them
    -- lets downstream tests reconcile header vs. sum(lines).
    subtotal_amount          numeric(18,2) NOT NULL DEFAULT 0,   -- excl. tax, transaction currency
    tax_amount               numeric(18,2) NOT NULL DEFAULT 0,   -- estimate; legally binding tax is on the invoice
    total_amount             numeric(18,2) NOT NULL DEFAULT 0,
    note                     text,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    CONSTRAINT ck_so_cancel_reason CHECK ((status = 'CANCELLED') = (cancel_reason_code IS NOT NULL)),
    CONSTRAINT ck_so_total CHECK (total_amount = subtotal_amount + tax_amount)
);
SELECT ref.attach_touch_trigger('sales.sales_order');
CREATE INDEX ix_so_customer   ON sales.sales_order (customer_id, order_date);
CREATE INDEX ix_so_status     ON sales.sales_order (status) WHERE status NOT IN ('CLOSED', 'CANCELLED');
CREATE INDEX ix_so_updated_at ON sales.sales_order (updated_at);
CREATE UNIQUE INDEX ux_so_customer_po ON sales.sales_order (customer_id, customer_po_number)
    WHERE customer_po_number IS NOT NULL AND status <> 'CANCELLED';

CREATE TABLE sales.sales_order_line (
    sales_order_line_id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sales_order_id           bigint NOT NULL REFERENCES sales.sales_order,
    line_number              integer NOT NULL CHECK (line_number > 0),
    product_id               bigint NOT NULL REFERENCES mdm.product,
    warehouse_id             bigint NOT NULL REFERENCES mdm.warehouse,
    uom_code                 text   NOT NULL REFERENCES ref.unit_of_measure,
    quantity_ordered         numeric(18,3) NOT NULL CHECK (quantity_ordered > 0),
    quantity_shipped         numeric(18,3) NOT NULL DEFAULT 0 CHECK (quantity_shipped >= 0),
    quantity_cancelled       numeric(18,3) NOT NULL DEFAULT 0 CHECK (quantity_cancelled >= 0),
    unit_list_price          numeric(18,4) NOT NULL CHECK (unit_list_price >= 0),  -- price list price at order date
    unit_price               numeric(18,4) NOT NULL CHECK (unit_price >= 0),       -- negotiated price
    discount_rate            numeric(5,4)  NOT NULL DEFAULT 0 CHECK (discount_rate >= 0 AND discount_rate < 1),
    line_amount              numeric(18,2) NOT NULL,                               -- excl. tax
    tax_category_code        text NOT NULL REFERENCES ref.tax_category,
    tax_rate                 numeric(5,4) NOT NULL,                                -- snapshot at order date
    requested_delivery_date  date,
    line_status              text NOT NULL DEFAULT 'OPEN' CHECK (line_status IN
                               ('OPEN', 'PARTIALLY_SHIPPED', 'SHIPPED', 'CANCELLED')),
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    UNIQUE (sales_order_id, line_number),
    CONSTRAINT ck_sol_qty CHECK (quantity_shipped + quantity_cancelled <= quantity_ordered)
);
SELECT ref.attach_touch_trigger('sales.sales_order_line');
CREATE INDEX ix_sol_product    ON sales.sales_order_line (product_id);
CREATE INDEX ix_sol_updated_at ON sales.sales_order_line (updated_at);

-- Append-only status log, written by trigger so that it is complete no matter
-- which client (API, batch, manual SQL) changed the status.
CREATE TABLE sales.sales_order_status_history (
    sales_order_status_history_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sales_order_id  bigint NOT NULL REFERENCES sales.sales_order,
    from_status     text,
    to_status       text NOT NULL,
    changed_at      timestamptz NOT NULL DEFAULT clock_timestamp(),
    changed_by      text NOT NULL
);
CREATE INDEX ix_sosh_order ON sales.sales_order_status_history (sales_order_id, changed_at);

CREATE OR REPLACE FUNCTION sales.tg_sales_order_status()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    allowed constant jsonb := '{
        "DRAFT":             ["CREDIT_HOLD", "CONFIRMED", "CANCELLED"],
        "CREDIT_HOLD":       ["CONFIRMED", "CANCELLED"],
        "CONFIRMED":         ["CREDIT_HOLD", "PARTIALLY_SHIPPED", "SHIPPED", "CANCELLED"],
        "PARTIALLY_SHIPPED": ["SHIPPED", "CLOSED"],
        "SHIPPED":           ["CLOSED"],
        "CLOSED":            [],
        "CANCELLED":         []
    }';
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'DRAFT' THEN
            RAISE EXCEPTION 'sales order must be created as DRAFT (got %)', NEW.status
                USING ERRCODE = 'check_violation';
        END IF;
        INSERT INTO sales.sales_order_status_history (sales_order_id, from_status, to_status, changed_at, changed_by)
        VALUES (NEW.sales_order_id, NULL, NEW.status, NEW.created_at, NEW.created_by);
    ELSIF NEW.status IS DISTINCT FROM OLD.status THEN
        IF NOT (allowed -> OLD.status) ? NEW.status THEN
            RAISE EXCEPTION 'illegal sales order status transition % -> %', OLD.status, NEW.status
                USING ERRCODE = 'check_violation';
        END IF;
        INSERT INTO sales.sales_order_status_history (sales_order_id, from_status, to_status, changed_at, changed_by)
        VALUES (NEW.sales_order_id, OLD.status, NEW.status, NEW.updated_at, NEW.updated_by);
    END IF;
    RETURN NULL;
END;
$$;
-- AFTER trigger: runs after trg_touch_row has populated audit columns.
CREATE TRIGGER trg_sales_order_status
    AFTER INSERT OR UPDATE OF status ON sales.sales_order
    FOR EACH ROW EXECUTE FUNCTION sales.tg_sales_order_status();

-- ================================================================ shipment
-- Milestone timestamps (picked_at, shipped_at, delivered_at) make this table
-- directly usable as an accumulating snapshot fact.
CREATE TABLE fulfillment.shipment (
    shipment_id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_number    text NOT NULL UNIQUE,
    sales_order_id     bigint NOT NULL REFERENCES sales.sales_order,
    warehouse_id       bigint NOT NULL REFERENCES mdm.warehouse,
    ship_to_site_id    bigint NOT NULL REFERENCES mdm.customer_site,
    carrier_code       text CHECK (carrier_code IN ('CARRIER_A', 'CARRIER_B', 'CARRIER_C', 'OWN_FLEET', 'FORWARDER')),
    tracking_number    text,
    status             text NOT NULL DEFAULT 'PLANNED' CHECK (status IN
                         ('PLANNED', 'PICKED', 'SHIPPED', 'DELIVERED', 'CANCELLED')),
    planned_ship_date  date NOT NULL,
    ship_date          date,          -- business date of goods issue = revenue recognition date (出荷基準)
    posting_date       date,          -- 計上日; differs from ship_date when the period was already closed
    picked_at          timestamptz,
    shipped_at         timestamptz,
    delivered_at       timestamptz,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    CONSTRAINT ck_shipment_shipped CHECK (
        (status IN ('SHIPPED', 'DELIVERED')) = (ship_date IS NOT NULL AND posting_date IS NOT NULL AND shipped_at IS NOT NULL)),
    CONSTRAINT ck_shipment_posting CHECK (posting_date IS NULL OR posting_date >= ship_date)
);
SELECT ref.attach_touch_trigger('fulfillment.shipment');
CREATE INDEX ix_shipment_order      ON fulfillment.shipment (sales_order_id);
CREATE INDEX ix_shipment_updated_at ON fulfillment.shipment (updated_at);

CREATE TABLE fulfillment.shipment_line (
    shipment_line_id     bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_id          bigint NOT NULL REFERENCES fulfillment.shipment,
    line_number          integer NOT NULL CHECK (line_number > 0),
    sales_order_line_id  bigint NOT NULL REFERENCES sales.sales_order_line,
    product_id           bigint NOT NULL REFERENCES mdm.product,     -- denormalised for convenience
    quantity             numeric(18,3) NOT NULL CHECK (quantity > 0),
    unit_cost_jpy        numeric(18,2) NOT NULL,                     -- standard cost at ship date -> COGS
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    UNIQUE (shipment_id, line_number),
    UNIQUE (shipment_id, sales_order_line_id)
);
SELECT ref.attach_touch_trigger('fulfillment.shipment_line');
CREATE INDEX ix_shipment_line_sol ON fulfillment.shipment_line (sales_order_line_id);

-- =================================================================== returns
CREATE TABLE fulfillment.sales_return (
    sales_return_id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    return_number     text NOT NULL UNIQUE,
    customer_id       bigint NOT NULL REFERENCES mdm.customer,
    shipment_id       bigint NOT NULL REFERENCES fulfillment.shipment,
    reason_code       text NOT NULL CHECK (reason_code IN ('DEFECTIVE', 'DAMAGED_IN_TRANSIT', 'WRONG_ITEM', 'EXCESS_STOCK', 'OTHER')),
    status            text NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED', 'RECEIVED', 'REJECTED', 'CLOSED')),
    requested_date    date NOT NULL,
    received_date     date,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('fulfillment.sales_return');

CREATE TABLE fulfillment.sales_return_line (
    sales_return_line_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sales_return_id      bigint NOT NULL REFERENCES fulfillment.sales_return,
    line_number          integer NOT NULL CHECK (line_number > 0),
    shipment_line_id     bigint NOT NULL REFERENCES fulfillment.shipment_line,
    quantity             numeric(18,3) NOT NULL CHECK (quantity > 0),
    disposition          text CHECK (disposition IN ('RESTOCK', 'SCRAP', 'RETURN_TO_VENDOR')),
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    UNIQUE (sales_return_id, line_number)
);
SELECT ref.attach_touch_trigger('fulfillment.sales_return_line');

-- =================================================================== billing
CREATE TABLE billing.billing_run (
    billing_run_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    run_number        text NOT NULL UNIQUE,
    closing_date      date NOT NULL,                 -- 締日
    closing_day       smallint NOT NULL,             -- which customers (by payment term closing day)
    status            text NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    invoice_count     integer NOT NULL DEFAULT 0,
    started_at        timestamptz NOT NULL DEFAULT clock_timestamp(),
    completed_at      timestamptz,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('billing.billing_run');

-- One table for invoices and credit memos (赤伝). Amounts of credit memos are
-- negative, so SUM() over invoices yields net billed revenue.
CREATE TABLE billing.invoice (
    invoice_id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_number          text NOT NULL UNIQUE,
    invoice_type            text NOT NULL CHECK (invoice_type IN ('INVOICE', 'CREDIT_MEMO')),
    customer_id             bigint NOT NULL REFERENCES mdm.customer,
    bill_to_site_id         bigint NOT NULL REFERENCES mdm.customer_site,
    billing_run_id          bigint REFERENCES billing.billing_run,      -- NULL for per-shipment invoices
    original_invoice_id     bigint REFERENCES billing.invoice,          -- for credit memos
    sales_return_id         bigint REFERENCES fulfillment.sales_return,
    billing_period_start    date,
    billing_period_end      date,                                        -- 締日
    invoice_date            date NOT NULL,
    due_date                date NOT NULL,
    currency_code           char(3) NOT NULL REFERENCES ref.currency,
    exchange_rate_to_jpy    numeric(18,6) NOT NULL CHECK (exchange_rate_to_jpy > 0),
    subtotal_amount         numeric(18,2) NOT NULL,                      -- excl. tax
    tax_amount              numeric(18,2) NOT NULL,                      -- = sum(invoice_tax_summary.tax_amount)
    total_amount            numeric(18,2) NOT NULL,
    -- 請求書の「鏡」: balance brought forward presentation used in Japanese
    -- periodic invoices. Informational; AR balances come from applications.
    previous_billed_amount  numeric(18,2),
    received_amount         numeric(18,2),
    carried_forward_amount  numeric(18,2),
    status                  text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'ISSUED', 'VOID')),
    issued_at               timestamptz,
    voided_at               timestamptz,
    void_reason             text,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    CONSTRAINT ck_invoice_total CHECK (total_amount = subtotal_amount + tax_amount),
    CONSTRAINT ck_invoice_sign  CHECK (
        (invoice_type = 'INVOICE' AND total_amount >= 0) OR (invoice_type = 'CREDIT_MEMO' AND total_amount <= 0)),
    CONSTRAINT ck_invoice_issued CHECK ((status = 'DRAFT') = (issued_at IS NULL)),
    CONSTRAINT ck_invoice_period CHECK (billing_period_end IS NULL OR billing_period_start <= billing_period_end)
);
SELECT ref.attach_touch_trigger('billing.invoice');
CREATE INDEX ix_invoice_customer   ON billing.invoice (customer_id, invoice_date);
CREATE INDEX ix_invoice_updated_at ON billing.invoice (updated_at);

CREATE TABLE billing.invoice_line (
    invoice_line_id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_id            bigint NOT NULL REFERENCES billing.invoice,
    line_number           integer NOT NULL CHECK (line_number > 0),
    source_type           text NOT NULL CHECK (source_type IN ('SHIPMENT', 'RETURN', 'ADJUSTMENT')),
    shipment_line_id      bigint REFERENCES fulfillment.shipment_line,
    sales_return_line_id  bigint REFERENCES fulfillment.sales_return_line,
    product_id            bigint REFERENCES mdm.product,
    description           text NOT NULL,
    quantity              numeric(18,3) NOT NULL,
    unit_price            numeric(18,4) NOT NULL,
    line_amount           numeric(18,2) NOT NULL,        -- excl. tax, signed
    tax_category_code     text NOT NULL REFERENCES ref.tax_category,
    tax_rate              numeric(5,4) NOT NULL,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    UNIQUE (invoice_id, line_number),
    CONSTRAINT ck_invoice_line_source CHECK (
        (source_type = 'SHIPMENT'   AND shipment_line_id IS NOT NULL AND sales_return_line_id IS NULL) OR
        (source_type = 'RETURN'     AND sales_return_line_id IS NOT NULL AND shipment_line_id IS NULL) OR
        (source_type = 'ADJUSTMENT' AND shipment_line_id IS NULL AND sales_return_line_id IS NULL))
);
SELECT ref.attach_touch_trigger('billing.invoice_line');
CREATE INDEX ix_invoice_line_shipment_line ON billing.invoice_line (shipment_line_id);

-- 適格請求書: consumption tax is computed and rounded once per tax rate per
-- invoice, NOT per line. Hence sum(line tax) <> invoice tax is expected, and
-- this table is the authoritative tax amount.
CREATE TABLE billing.invoice_tax_summary (
    invoice_id         bigint NOT NULL REFERENCES billing.invoice,
    tax_category_code  text   NOT NULL REFERENCES ref.tax_category,
    tax_rate           numeric(5,4) NOT NULL,
    taxable_amount     numeric(18,2) NOT NULL,
    tax_amount         numeric(18,2) NOT NULL,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (invoice_id, tax_category_code, tax_rate)
);
SELECT ref.attach_touch_trigger('billing.invoice_tax_summary');

-- ======================================================================== AR
CREATE TABLE ar.receipt (
    receipt_id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    receipt_number       text NOT NULL UNIQUE,
    receipt_date         date NOT NULL,                -- 入金日
    payment_method       text NOT NULL CHECK (payment_method IN
                           ('BANK_TRANSFER', 'ELECTRONIC_RECORD', 'CHECK', 'OFFSET')),   -- 振込 / でんさい / 小切手 / 相殺
    bank_account_code    text NOT NULL,
    bank_statement_ref   text,                          -- line id of the imported bank statement
    payer_name           text NOT NULL,                 -- 振込名義 as received (half-width kana)
    customer_id          bigint REFERENCES mdm.customer,   -- NULL until identified
    currency_code        char(3) NOT NULL REFERENCES ref.currency,
    amount               numeric(18,2) NOT NULL CHECK (amount > 0),
    status               text NOT NULL DEFAULT 'UNIDENTIFIED' CHECK (status IN
                           ('UNIDENTIFIED', 'UNAPPLIED', 'PARTIALLY_APPLIED', 'APPLIED')),
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    CONSTRAINT ck_receipt_identified CHECK ((status = 'UNIDENTIFIED') = (customer_id IS NULL))
);
SELECT ref.attach_touch_trigger('ar.receipt');
CREATE INDEX ix_receipt_customer   ON ar.receipt (customer_id, receipt_date);
CREATE INDEX ix_receipt_updated_at ON ar.receipt (updated_at);

-- 消込. Append-only: a mistaken application is reversed by a new row with the
-- negated amount pointing at the original (reverses_application_id). Never
-- UPDATE or DELETE. This yields a clean event stream for AR balance facts.
--
-- application_type
--   INVOICE    cash from the receipt applied to an invoice
--   BANK_FEE   振込手数料 deducted by the customer; reduces the invoice balance
--              without cash (receipt_id still set to tie it to the payment)
--   WRITE_OFF  small differences / bad debt
--   ON_ACCOUNT cash kept as customer credit (前受金/仮受金), no invoice
CREATE TABLE ar.receipt_application (
    receipt_application_id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    receipt_id               bigint NOT NULL REFERENCES ar.receipt,
    invoice_id               bigint REFERENCES billing.invoice,
    application_type         text NOT NULL CHECK (application_type IN ('INVOICE', 'BANK_FEE', 'WRITE_OFF', 'ON_ACCOUNT')),
    applied_amount           numeric(18,2) NOT NULL CHECK (applied_amount <> 0),
    applied_date             date NOT NULL,
    reverses_application_id  bigint UNIQUE REFERENCES ar.receipt_application,
    created_at               timestamptz NOT NULL DEFAULT clock_timestamp(),
    created_by               text NOT NULL,
    CONSTRAINT ck_ra_invoice CHECK ((application_type = 'ON_ACCOUNT') = (invoice_id IS NULL)),
    CONSTRAINT ck_ra_sign    CHECK ((reverses_application_id IS NULL) = (applied_amount > 0))
);
CREATE INDEX ix_ra_receipt ON ar.receipt_application (receipt_id);
CREATE INDEX ix_ra_invoice ON ar.receipt_application (invoice_id);

CREATE OR REPLACE FUNCTION ar.tg_receipt_application_immutable()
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
       i.total_amount,
       COALESCE(sum(a.applied_amount), 0)                       AS settled_amount,
       i.total_amount - COALESCE(sum(a.applied_amount), 0)      AS open_amount
FROM billing.invoice i
LEFT JOIN ar.receipt_application a ON a.invoice_id = i.invoice_id
WHERE i.status = 'ISSUED'
GROUP BY i.invoice_id;
