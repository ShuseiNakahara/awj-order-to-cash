-- =============================================================================
-- V5: 出荷、請求、債権、連携
--   AdventureWorks の範囲は受注までである (ヘッダーごとに 1 つの ShipDate を持つ)。
--   ここで定義するものはすべて新規であり、日本の中堅企業向け ERP の一般的な運用に基づいて設計し、
--   AdventureWorks のヘッダー / 明細の形式に合わせて命名している。
--
-- 粒度 (全体の一覧は docs/data-engineering.md を参照):
--   sales_order_detail   受注の商品ごとに 1 行
--   shipment_detail      出荷の受注明細ごとに 1 行 (分納)
--   invoice_detail       請求書の出荷明細または返品明細ごとに 1 行
--   receipt_application  (入金、請求書、消込) の出来事ごとに 1 行。追加専用
-- =============================================================================
CREATE SEQUENCE fulfillment.shipment_number_seq;
CREATE SEQUENCE fulfillment.sales_return_number_seq;
CREATE SEQUENCE billing.invoice_number_seq;
CREATE SEQUENCE billing.billing_run_number_seq;
CREATE SEQUENCE ar.receipt_number_seq;

-- ==================================================================== 出荷
-- 各段階の日時 (picked_at、shipped_at、delivered_at) を持つため、
-- このテーブルはそのまま累積スナップショットのファクトとして使用できる。
CREATE TABLE fulfillment.shipment_header (
    shipment_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_number text NOT NULL UNIQUE,
    sales_order_id bigint NOT NULL REFERENCES sales.sales_order_header,
    location_id bigint NOT NULL REFERENCES production.location,
    ship_to_address_id bigint NOT NULL REFERENCES person.address,
    ship_method_id bigint REFERENCES purchasing.ship_method,
    tracking_number text,
    status text NOT NULL DEFAULT 'PLANNED' CHECK (
        status IN
        ('PLANNED', 'PICKED', 'SHIPPED', 'DELIVERED', 'CANCELLED')
    ),
    planned_ship_date date NOT NULL,
    ship_date date,          -- 出庫の業務日付 = 売上の計上日 (出荷基準)
    posting_date date,          -- 計上日。期間がすでに締められていた場合は ship_date と異なる
    picked_at timestamptz,
    shipped_at timestamptz,
    delivered_at timestamptz,
    CONSTRAINT ck_shipment_shipped CHECK (
        (status IN ('SHIPPED', 'DELIVERED'))
        = (ship_date IS NOT NULL AND posting_date IS NOT NULL AND shipped_at IS NOT NULL)
    ),
    CONSTRAINT ck_shipment_posting CHECK (posting_date IS NULL OR posting_date >= ship_date)
);
SELECT public.add_audit('fulfillment.shipment_header');
CREATE INDEX ix_shipment_order ON fulfillment.shipment_header (sales_order_id);
CREATE INDEX ix_shipment_updated_at ON fulfillment.shipment_header (updated_at);
-- 請求処理: 出荷済みで未請求の明細を速く検索する
CREATE INDEX ix_shipment_posting ON fulfillment.shipment_header (posting_date) WHERE status IN ('SHIPPED', 'DELIVERED');

CREATE TABLE fulfillment.shipment_detail (
    shipment_detail_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    shipment_id bigint NOT NULL REFERENCES fulfillment.shipment_header,
    line_number integer NOT NULL CHECK (line_number > 0),
    sales_order_detail_id bigint NOT NULL REFERENCES sales.sales_order_detail,
    product_id bigint NOT NULL REFERENCES production.product,     -- 参照しやすいように重複して保持する
    quantity numeric(18, 3) NOT NULL CHECK (quantity > 0),
    standard_cost numeric(18, 2) NOT NULL,                     -- 出荷日時点の標準原価 -> 売上原価
    UNIQUE (shipment_id, line_number),
    UNIQUE (shipment_id, sales_order_detail_id)
);
SELECT public.add_audit('fulfillment.shipment_detail');
CREATE INDEX ix_shipment_detail_sod ON fulfillment.shipment_detail (sales_order_detail_id);

-- ====================================================================== 返品
CREATE TABLE fulfillment.sales_return_header (
    sales_return_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    return_number text NOT NULL UNIQUE,
    customer_id bigint NOT NULL REFERENCES sales.customer,
    shipment_id bigint NOT NULL REFERENCES fulfillment.shipment_header,
    reason_code text NOT NULL CHECK (
        reason_code IN ('DEFECTIVE', 'DAMAGED_IN_TRANSIT', 'WRONG_ITEM', 'EXCESS_STOCK', 'OTHER')
    ),
    status text NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED', 'RECEIVED', 'REJECTED', 'CLOSED')),
    requested_date date NOT NULL,
    received_date date
);
SELECT public.add_audit('fulfillment.sales_return_header');
CREATE INDEX ix_return_customer ON fulfillment.sales_return_header (customer_id, status);

CREATE TABLE fulfillment.sales_return_detail (
    sales_return_detail_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sales_return_id bigint NOT NULL REFERENCES fulfillment.sales_return_header,
    line_number integer NOT NULL CHECK (line_number > 0),
    shipment_detail_id bigint NOT NULL REFERENCES fulfillment.shipment_detail,
    quantity numeric(18, 3) NOT NULL CHECK (quantity > 0),
    disposition text CHECK (disposition IN ('RESTOCK', 'SCRAP', 'RETURN_TO_VENDOR')),
    UNIQUE (sales_return_id, line_number)
);
SELECT public.add_audit('fulfillment.sales_return_detail');

-- ====================================================================== 請求
CREATE TABLE billing.billing_run (
    billing_run_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    run_number text NOT NULL UNIQUE,
    closing_date date NOT NULL,                 -- 締日
    closing_day smallint NOT NULL,             -- 対象の得意先 (支払条件の締日で指定)
    status text NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    invoice_count integer NOT NULL DEFAULT 0,
    started_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    completed_at timestamptz
);
SELECT public.add_audit('billing.billing_run');

-- 請求書と赤伝を 1 つのテーブルで扱う。赤伝の金額は負の値であるため、
-- 請求書全体の SUM() が純請求額になる。
CREATE TABLE billing.invoice_header (
    invoice_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_number text NOT NULL UNIQUE,
    invoice_type text NOT NULL CHECK (invoice_type IN ('INVOICE', 'CREDIT_MEMO')),
    customer_id bigint NOT NULL REFERENCES sales.customer,
    bill_to_address_id bigint NOT NULL REFERENCES person.address,
    billing_run_id bigint REFERENCES billing.billing_run,      -- 都度請求の請求書では NULL
    original_invoice_id bigint REFERENCES billing.invoice_header,          -- 赤伝用
    sales_return_id bigint REFERENCES fulfillment.sales_return_header,
    billing_period_start date,
    billing_period_end date,                                        -- 締日
    invoice_date date NOT NULL,
    due_date date NOT NULL,                                       -- 支払期日 (受注の納期ではない)
    currency_code char(3) NOT NULL REFERENCES sales.currency,
    currency_rate_id bigint REFERENCES sales.currency_rate,
    exchange_rate_to_jpy numeric(18, 6) NOT NULL CHECK (exchange_rate_to_jpy > 0),
    sub_total numeric(18, 2) NOT NULL,                      -- 税抜
    tax_amt numeric(18, 2) NOT NULL,                      -- = sum(invoice_tax_summary.tax_amt)
    total_due numeric(18, 2) NOT NULL,
    -- 請求書の「鏡」: 日本の締め請求の請求書に記載する、前回からの繰越。
    -- 参考情報であり、売掛金の残高は消込から算出する。
    previous_billed_amount numeric(18, 2),
    received_amount numeric(18, 2),
    carried_forward_amount numeric(18, 2),
    status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'ISSUED', 'VOID')),
    issued_at timestamptz,
    voided_at timestamptz,
    void_reason text,
    CONSTRAINT ck_invoice_currency_rate CHECK ((currency_code = 'JPY') = (currency_rate_id IS NULL)),
    CONSTRAINT ck_invoice_total CHECK (total_due = sub_total + tax_amt),
    CONSTRAINT ck_invoice_sign CHECK (
        (invoice_type = 'INVOICE' AND total_due >= 0) OR (invoice_type = 'CREDIT_MEMO' AND total_due <= 0)
    ),
    CONSTRAINT ck_invoice_issued CHECK ((status = 'DRAFT') = (issued_at IS NULL)),
    CONSTRAINT ck_invoice_period CHECK (billing_period_end IS NULL OR billing_period_start <= billing_period_end)
);
SELECT public.add_audit('billing.invoice_header');
CREATE INDEX ix_invoice_customer ON billing.invoice_header (customer_id, invoice_date);
CREATE INDEX ix_invoice_updated_at ON billing.invoice_header (updated_at);

CREATE TABLE billing.invoice_detail (
    invoice_detail_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_id bigint NOT NULL REFERENCES billing.invoice_header,
    line_number integer NOT NULL CHECK (line_number > 0),
    source_type text NOT NULL CHECK (source_type IN ('SHIPMENT', 'RETURN', 'ADJUSTMENT')),
    shipment_detail_id bigint REFERENCES fulfillment.shipment_detail,
    sales_return_detail_id bigint REFERENCES fulfillment.sales_return_detail,
    product_id bigint REFERENCES production.product,
    description text NOT NULL,
    quantity numeric(18, 3) NOT NULL,
    unit_price numeric(18, 4) NOT NULL,
    line_total numeric(18, 2) NOT NULL,        -- 税抜、符号付き
    tax_category_code text NOT NULL REFERENCES sales.tax_category,
    tax_rate numeric(5, 4) NOT NULL,
    UNIQUE (invoice_id, line_number),
    CONSTRAINT ck_invoice_detail_source CHECK (
        (source_type = 'SHIPMENT' AND shipment_detail_id IS NOT NULL AND sales_return_detail_id IS NULL)
        OR (source_type = 'RETURN' AND sales_return_detail_id IS NOT NULL AND shipment_detail_id IS NULL)
        OR (source_type = 'ADJUSTMENT' AND shipment_detail_id IS NULL AND sales_return_detail_id IS NULL)
    )
);
SELECT public.add_audit('billing.invoice_detail');
CREATE INDEX ix_invoice_detail_shipment ON billing.invoice_detail (shipment_detail_id);
CREATE INDEX ix_invoice_detail_return ON billing.invoice_detail (sales_return_detail_id);

-- 適格請求書: 消費税は明細ごとではなく、請求書 1 枚につき税率ごとに 1 回だけ計算して丸める。
-- そのため、sum(明細の税額) と請求書の税額は一致しないことがある。
-- 正式な税額は、このテーブルの値である。
CREATE TABLE billing.invoice_tax_summary (
    invoice_id bigint NOT NULL REFERENCES billing.invoice_header,
    tax_category_code text NOT NULL REFERENCES sales.tax_category,
    tax_rate numeric(5, 4) NOT NULL,
    taxable_amount numeric(18, 2) NOT NULL,
    tax_amt numeric(18, 2) NOT NULL,
    PRIMARY KEY (invoice_id, tax_category_code, tax_rate)
);
SELECT public.add_audit('billing.invoice_tax_summary');

-- ====================================================================== 債権
CREATE TABLE ar.receipt (
    receipt_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    receipt_number text NOT NULL UNIQUE,
    receipt_date date NOT NULL,                -- 入金日
    payment_method text NOT NULL CHECK (
        payment_method IN
        ('BANK_TRANSFER', 'ELECTRONIC_RECORD', 'CHECK', 'OFFSET')
    ),   -- 振込 / でんさい / 小切手 / 相殺
    bank_account_code text NOT NULL,
    bank_statement_ref text,                          -- 取り込んだ銀行の入出金明細の行 ID
    payer_name text NOT NULL,                 -- 受け取ったままの振込名義 (半角カナ)
    customer_id bigint REFERENCES sales.customer,   -- 得意先を特定するまでは NULL
    currency_code char(3) NOT NULL REFERENCES sales.currency,
    amount numeric(18, 2) NOT NULL CHECK (amount > 0),
    status text NOT NULL DEFAULT 'UNIDENTIFIED' CHECK (
        status IN
        ('UNIDENTIFIED', 'UNAPPLIED', 'PARTIALLY_APPLIED', 'APPLIED')
    ),
    CONSTRAINT ck_receipt_identified CHECK ((status = 'UNIDENTIFIED') = (customer_id IS NULL))
);
SELECT public.add_audit('ar.receipt');
CREATE INDEX ix_receipt_customer ON ar.receipt (customer_id, receipt_date);
CREATE INDEX ix_receipt_updated_at ON ar.receipt (updated_at);

-- 振込名義 (銀行の入出金明細に記載される支払元の名称、半角カナ)。
-- この別名を使用して、入金を得意先と照合する。
-- 一致しない名義は、現実にも起こる「未確認入金」の原因になる。
CREATE TABLE ar.customer_payer_alias (
    customer_id bigint NOT NULL REFERENCES sales.customer,
    payer_name text NOT NULL,
    PRIMARY KEY (customer_id, payer_name)
);
SELECT public.add_audit('ar.customer_payer_alias');
CREATE INDEX ix_payer_alias_name ON ar.customer_payer_alias (payer_name);

-- 消込。追加専用である。誤った消込は、符号を反転した金額の新しい行で取り消し、
-- 元の行を reverses_application_id で参照する。UPDATE と DELETE は行わない。
-- これにより、売掛金残高のファクトにそのまま使用できる、追加だけのイベントの記録になる。
--
-- application_type
--   INVOICE    入金を請求書に充当する
--   BANK_FEE   得意先が差し引いた振込手数料。入金を伴わずに請求残を減らす
--              (支払と対応付けるため、receipt_id は設定する)
--   WRITE_OFF  少額の差額 / 貸倒れ
--   CREDIT_MEMO  赤伝の相殺。得意先は通常、請求額から赤伝の額を差し引いて 1 回で振り込む。
--              赤伝の符号 (-) のまま保存する。これにより、伝票ごとに
--              open_amount = total_due - sum(applied_amount) が成り立ち、入金ごとに
--              sum(INVOICE, CREDIT_MEMO, ON_ACCOUNT, SUSPENSE) = 充当した入金額 が成り立つ
--   ON_ACCOUNT 前受金。商品を渡す前に受け取った代金。請求書はない
--   SUSPENSE   仮受金。目的が不明な入金。請求書はない。
--              目的が判明したら、この行を取り消し、正しい種別の行を追加する
CREATE TABLE ar.receipt_application (
    receipt_application_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    receipt_id bigint NOT NULL REFERENCES ar.receipt,
    invoice_id bigint REFERENCES billing.invoice_header,
    application_type text NOT NULL CHECK (
        application_type IN
        ('INVOICE', 'CREDIT_MEMO', 'BANK_FEE', 'WRITE_OFF', 'ON_ACCOUNT', 'SUSPENSE')
    ),
    applied_amount numeric(18, 2) NOT NULL CHECK (applied_amount <> 0),
    applied_date date NOT NULL,
    reverses_application_id bigint UNIQUE REFERENCES ar.receipt_application,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    created_by text NOT NULL,
    CONSTRAINT ck_ra_invoice CHECK ((application_type IN ('ON_ACCOUNT', 'SUSPENSE')) = (invoice_id IS NULL)),
    CONSTRAINT ck_ra_sign CHECK (
        (reverses_application_id IS NULL)
        = (CASE WHEN application_type = 'CREDIT_MEMO' THEN applied_amount < 0 ELSE applied_amount > 0 END)
    )
);
CREATE INDEX ix_ra_receipt ON ar.receipt_application (receipt_id);
CREATE INDEX ix_ra_invoice ON ar.receipt_application (invoice_id);
CREATE INDEX ix_ra_created_at ON ar.receipt_application (created_at);
COMMENT ON COLUMN ar.receipt_application.applied_amount IS
'消込の対象の伝票と同じ符号を持つ。請求書では正、赤伝では負の値になる。'
'取り消しの行は逆の符号を持つ。';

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

-- ----------------------------------------------------------------- ビュー
-- 売掛金の年齢分析に使用する、未消込の請求書。API が使用する。
-- 下流では、このビューを抽出せず、元のテーブルから作成し直すことを推奨する。
CREATE VIEW ar.v_invoice_open_item AS
SELECT
    i.invoice_id,
    i.invoice_number,
    i.invoice_type,
    i.customer_id,
    i.invoice_date,
    i.due_date,
    i.currency_code,
    i.total_due,
    coalesce(sum(a.applied_amount), 0) AS settled_amount,
    i.total_due - coalesce(sum(a.applied_amount), 0) AS open_amount
FROM billing.invoice_header AS i
LEFT JOIN ar.receipt_application AS a ON i.invoice_id = a.invoice_id
WHERE i.status = 'ISSUED'
GROUP BY i.invoice_id;

-- ==================================================================== 連携
-- 下流のパイプラインは、2 つの取り込み方法を使用できる。
--   1. すべての業務テーブルの行単位の CDC  -> 「データベースで何が変わったか」
--   2. outbox のドメインイベント           -> 「業務で何が起きたか」
-- 2 つは互いに補完する。docs/data-engineering.md を参照。
CREATE TABLE integration.outbox_event (
    event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),  -- PG13 以降の標準関数
    aggregate_type text NOT NULL,      -- 例: SalesOrder。Kafka のトピック名の末尾になる
    aggregate_id text NOT NULL,      -- 業務キー (例: SO-202612-000123)。メッセージのキーになる
    event_type text NOT NULL,      -- 例: SalesOrderConfirmed
    event_version smallint NOT NULL DEFAULT 1,   -- payload のスキーマの版
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp(),  -- 処理時刻
    business_date date,                                            -- 業務日付
    principal text NOT NULL,      -- 実行者 (OIDC の sub / クライアント ID)
    trace_id text,                      -- W3C traceparent の trace-id。イベントと API の要求を対応付ける
    payload jsonb NOT NULL
);
CREATE INDEX ix_outbox_occurred_at ON integration.outbox_event (occurred_at);

COMMENT ON TABLE integration.outbox_event IS
'トランザクショナル outbox。CDC で取得した後の行は、保持期間の処理によって削除されることがある。'
'利用者は、このテーブルを永続的なログとして扱わないこと。';

CREATE TABLE integration.idempotency_key (
    idempotency_key text NOT NULL,
    principal text NOT NULL,
    request_method text NOT NULL,
    request_path text NOT NULL,
    request_hash text NOT NULL,      -- 正規化した要求本文の SHA-256
    response_status smallint,
    response_body jsonb,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at timestamptz NOT NULL DEFAULT clock_timestamp() + interval '24 hours',
    PRIMARY KEY (principal, idempotency_key)
);
CREATE INDEX ix_idempotency_expires ON integration.idempotency_key (expires_at);
