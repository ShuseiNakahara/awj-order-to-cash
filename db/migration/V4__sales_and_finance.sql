-- =============================================================================
-- V4: AdventureWorks の Sales と、その前提となる財務の設定
--
-- 日本の企業間取引のために、仕切価格の価格表、カテゴリー別の消費税、
-- 締日のある支払条件、与信限度額を追加している。
-- =============================================================================
SELECT set_config('app.principal', 'migration', TRUE);

-- ------------------------------------------------------------- テリトリー
-- AdventureWorks と同じく階層を持たず、グループだけを持つ。
-- 累計値 (SalesYTD など) は、下流のモデルで算出する。
CREATE TABLE sales.sales_territory (
    territory_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    territory_code text NOT NULL UNIQUE,
    name text NOT NULL UNIQUE,
    country_region_code char(2) REFERENCES person.country_region,   -- NULL は複数の国にまたがることを表す (APAC)
    group_name text NOT NULL                               -- AW では Group (予約語)
);
SELECT public.add_audit('sales.sales_territory');
ALTER TABLE person.state_province ADD FOREIGN KEY (territory_id) REFERENCES sales.sales_territory;

CREATE TABLE sales.sales_person (
    business_entity_id bigint PRIMARY KEY REFERENCES human_resources.employee,
    territory_id bigint REFERENCES sales.sales_territory,     -- 現在の値。履歴は sales_territory_history にある
    sales_quota numeric(18, 0) CHECK (sales_quota > 0)        -- 現在の年間目標 (JPY)
);
SELECT public.add_audit('sales.sales_person');

CREATE TABLE sales.sales_territory_history (
    business_entity_id bigint NOT NULL REFERENCES sales.sales_person,
    territory_id bigint NOT NULL REFERENCES sales.sales_territory,
    start_date date NOT NULL,
    end_date date,
    PRIMARY KEY (business_entity_id, start_date, territory_id),
    CONSTRAINT ck_sth_period CHECK (end_date IS NULL OR end_date >= start_date)
);
SELECT public.add_audit('sales.sales_territory_history');

CREATE TABLE sales.sales_person_quota_history (
    business_entity_id bigint NOT NULL REFERENCES sales.sales_person,
    quota_date date NOT NULL,
    sales_quota numeric(18, 0) NOT NULL CHECK (sales_quota > 0),
    PRIMARY KEY (business_entity_id, quota_date)
);
SELECT public.add_audit('sales.sales_person_quota_history');

-- -------------------------------------------------------------------- 通貨
CREATE TABLE sales.currency (
    currency_code char(3) PRIMARY KEY,               -- ISO 4217
    name text NOT NULL UNIQUE,
    minor_unit smallint NOT NULL CHECK (minor_unit BETWEEN 0 AND 4)  -- JPY = 0
);
SELECT public.add_audit('sales.currency');

CREATE TABLE sales.currency_rate (
    currency_rate_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    currency_rate_date date NOT NULL,
    from_currency_code char(3) NOT NULL REFERENCES sales.currency,
    to_currency_code char(3) NOT NULL REFERENCES sales.currency,
    average_rate numeric(18, 6) NOT NULL CHECK (average_rate > 0),      -- TTM (仲値)。換算に使用する
    end_of_day_rate numeric(18, 6) NOT NULL CHECK (end_of_day_rate > 0),
    UNIQUE (currency_rate_date, from_currency_code, to_currency_code),
    CONSTRAINT ck_currency_rate_pair CHECK (from_currency_code <> to_currency_code)
);
SELECT public.add_audit('sales.currency_rate');

-- ------------------------------------------------------------------ 消費税
-- 消費税率は、AdventureWorks のように州ではなく、商品カテゴリーと日付によって決まる
-- (2019年10月1日に、8% から標準税率 10% と軽減税率 8% に変わった)。
CREATE TABLE sales.tax_category (
    tax_category_code text PRIMARY KEY,   -- STANDARD / REDUCED / EXEMPT / EXPORT
    name text NOT NULL
);
SELECT public.add_audit('sales.tax_category');
ALTER TABLE production.product ADD FOREIGN KEY (tax_category_code) REFERENCES sales.tax_category;

CREATE TABLE sales.sales_tax_rate (
    sales_tax_rate_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tax_category_code text NOT NULL REFERENCES sales.tax_category,
    start_date date NOT NULL,
    end_date date,
    tax_rate numeric(5, 4) NOT NULL CHECK (tax_rate >= 0 AND tax_rate < 1),
    UNIQUE (tax_category_code, start_date),
    CONSTRAINT ck_sales_tax_rate_period CHECK (end_date IS NULL OR end_date >= start_date)
);
SELECT public.add_audit('sales.sales_tax_rate');

-- -------------------------------------------------------------------- 財務
CREATE TABLE finance.company (
    company_code text PRIMARY KEY,
    legal_name text NOT NULL,
    legal_name_en text NOT NULL,
    invoice_registration_number text NOT NULL,      -- 適格請求書発行事業者登録番号 (T + 13 桁)
    functional_currency_code char(3) NOT NULL REFERENCES sales.currency,
    fiscal_year_start_month smallint NOT NULL CHECK (fiscal_year_start_month BETWEEN 1 AND 12),
    business_time_zone text NOT NULL,      -- 業務日付はこのタイムゾーンで解釈する
    CONSTRAINT ck_company_invoice_regno CHECK (invoice_registration_number ~ '^T[0-9]{13}$')
);
SELECT public.add_audit('finance.company');

-- 日本の企業間取引の支払条件は、締日、支払月までの月数、支払日で表す
-- (例: 月末締め翌月末払い = 締日 31、+1 か月、支払日 31)。
CREATE TABLE finance.payment_term (
    payment_term_code text PRIMARY KEY,
    name text NOT NULL,
    billing_method text NOT NULL CHECK (billing_method IN ('PERIODIC', 'PER_SHIPMENT')),
    closing_day smallint CHECK (closing_day BETWEEN 1 AND 31),   -- 31 は月末。PER_SHIPMENT では NULL
    payment_month_offset smallint NOT NULL CHECK (payment_month_offset BETWEEN 0 AND 6),
    payment_day smallint CHECK (payment_day BETWEEN 1 AND 31),   -- 31 は月末
    net_days smallint CHECK (net_days >= 0),                  -- PER_SHIPMENT 用 (例: Net 30)
    CONSTRAINT ck_payment_term_shape CHECK (
        (billing_method = 'PERIODIC' AND closing_day IS NOT NULL AND payment_day IS NOT NULL)
        OR (billing_method = 'PER_SHIPMENT' AND net_days IS NOT NULL)
    )
);
SELECT public.add_audit('finance.payment_term');

-- 未締めか締め済みかを示すフラグを持つ会計期間。期間が CLOSED になった後の訂正は、
-- 次の未締めの期間に計上する。これが、下流のモデルで対応が必要になる「遅れて届く」調整の原因になる。
CREATE TABLE finance.fiscal_period (
    fiscal_year smallint NOT NULL,          -- FY2026 = 2026-04-01 .. 2027-03-31
    fiscal_period smallint NOT NULL CHECK (fiscal_period BETWEEN 1 AND 12),
    start_date date NOT NULL UNIQUE,
    end_date date NOT NULL,
    status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    closed_at timestamptz,
    PRIMARY KEY (fiscal_year, fiscal_period),
    CONSTRAINT ck_fiscal_period_dates CHECK (end_date >= start_date)
);
SELECT public.add_audit('finance.fiscal_period');

-- -------------------------------------------------------------------- 価格
-- 価格表。得意先ごとに 1 つを割り当てる。明細には、仕切価格をその期間とともに保持する。
CREATE TABLE sales.price_list (
    price_list_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    price_list_code text NOT NULL UNIQUE,
    name text NOT NULL,
    currency_code char(3) NOT NULL REFERENCES sales.currency
);
SELECT public.add_audit('sales.price_list');

CREATE TABLE sales.price_list_item (
    price_list_id bigint NOT NULL REFERENCES sales.price_list,
    product_id bigint NOT NULL REFERENCES production.product,
    start_date date NOT NULL,
    end_date date,
    unit_price numeric(18, 4) NOT NULL CHECK (unit_price >= 0),  -- 税抜
    PRIMARY KEY (price_list_id, product_id, start_date),
    CONSTRAINT ck_pli_period CHECK (end_date IS NULL OR end_date >= start_date)
);
SELECT public.add_audit('sales.price_list_item');

-- 価格表に加えて適用する、数量値引きと販売キャンペーン。
-- すべての商品は NO_DISCOUNT に属するため、すべての受注明細が特売を参照する。
CREATE TABLE sales.special_offer (
    special_offer_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    special_offer_code text NOT NULL UNIQUE,
    description text NOT NULL,
    discount_pct numeric(5, 4) NOT NULL DEFAULT 0 CHECK (discount_pct >= 0 AND discount_pct < 1),
    type text NOT NULL,           -- No Discount / Volume Discount / Discontinued Product など
    category text NOT NULL,           -- No Discount / Reseller
    start_date date NOT NULL,
    end_date date NOT NULL,
    min_qty integer NOT NULL DEFAULT 0 CHECK (min_qty >= 0),
    max_qty integer,
    CONSTRAINT ck_special_offer_period CHECK (end_date >= start_date),
    CONSTRAINT ck_special_offer_qty CHECK (max_qty IS NULL OR max_qty >= min_qty)
);
SELECT public.add_audit('sales.special_offer');

CREATE TABLE sales.special_offer_product (
    special_offer_id bigint NOT NULL REFERENCES sales.special_offer,
    product_id bigint NOT NULL REFERENCES production.product,
    PRIMARY KEY (special_offer_id, product_id)
);
SELECT public.add_audit('sales.special_offer_product');

-- ------------------------------------------------------------------- 得意先
-- 店舗は、関係者としての会社 (名称、住所、連絡先) を表す。
-- 得意先は、AWJ がその会社について管理する口座 (テリトリー、与信、支払条件) を表す。
CREATE TABLE sales.store (
    business_entity_id bigint PRIMARY KEY REFERENCES person.business_entity,
    name text NOT NULL,
    name_kana text,
    corporate_number char(13) UNIQUE,         -- 法人番号。他のシステムとの照合 (名寄せ) に使用する事実上のキー
    customer_segment text NOT NULL CHECK (
        customer_segment IN
        (
            'MASS_RETAILER',     -- 量販店
            'SPECIALTY_DEALER',  -- 専門店
            'ECOMMERCE',         -- EC 事業者
            'CORPORATE',         -- 法人直販 (シェアサイクル事業者など)
            'OVERSEAS_DISTRIBUTOR'
        )
    ),
    sales_person_id bigint REFERENCES sales.sales_person
);
SELECT public.add_audit('sales.store');

CREATE TABLE sales.customer (
    customer_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    store_id bigint NOT NULL UNIQUE REFERENCES sales.store,   -- 企業間取引だけを扱うため、PersonID を持たない
    territory_id bigint NOT NULL REFERENCES sales.sales_territory,
    account_number text NOT NULL UNIQUE,
    parent_customer_id bigint REFERENCES sales.customer,   -- 企業グループ (得意先の階層)
    price_list_id bigint NOT NULL REFERENCES sales.price_list,
    payment_term_code text NOT NULL REFERENCES finance.payment_term,
    currency_code char(3) NOT NULL REFERENCES sales.currency,
    tax_treatment text NOT NULL DEFAULT 'DOMESTIC' CHECK (tax_treatment IN ('DOMESTIC', 'EXPORT')),
    credit_limit_jpy numeric(18, 0) NOT NULL DEFAULT 0 CHECK (credit_limit_jpy >= 0),  -- 与信限度額
    credit_status text NOT NULL DEFAULT 'ACTIVE' CHECK (credit_status IN ('ACTIVE', 'ON_HOLD', 'BLOCKED')),
    invoice_delivery_method text NOT NULL DEFAULT 'EMAIL' CHECK (
        invoice_delivery_method IN ('EDI', 'EMAIL', 'POST', 'PORTAL')
    ),
    onboarded_on date NOT NULL,
    is_active boolean NOT NULL DEFAULT TRUE,
    CONSTRAINT ck_customer_not_own_parent CHECK (parent_customer_id IS DISTINCT FROM customer_id)
);
SELECT public.add_audit('sales.customer');
CREATE INDEX ix_customer_territory ON sales.customer (territory_id);
CREATE INDEX ix_customer_updated_at ON sales.customer (updated_at);

-- ==================================================================== 受注
-- 伝票番号は API が生成する (例: SO-202612-000123)。欠番が生じることがある
-- (欠番は、データ品質検査で見つかる現実的な事象である)。
CREATE SEQUENCE sales.sales_order_number_seq;

CREATE TABLE sales.sales_order_header (
    sales_order_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_date date NOT NULL,            -- 業務日付 (Asia/Tokyo)
    due_date date,                     -- 納期: 得意先が商品の受取を希望する日 (支払期日ではない)
    status text NOT NULL DEFAULT 'DRAFT' CHECK (
        status IN
        (
            'DRAFT', 'CREDIT_HOLD', 'CONFIRMED', 'PARTIALLY_SHIPPED',
            'SHIPPED', 'CLOSED', 'CANCELLED'
        )
    ),
    cancel_reason_code text CHECK (
        cancel_reason_code IN
        ('CUSTOMER_REQUEST', 'CREDIT_REJECTED', 'OUT_OF_STOCK', 'DUPLICATE', 'PRICE_DISPUTE', 'OTHER')
    ),
    order_channel text NOT NULL CHECK (order_channel IN ('EDI', 'WEB', 'SALES_REP', 'EMAIL_FAX')),
    sales_order_number text NOT NULL UNIQUE,
    purchase_order_number text,                     -- 先方注文番号
    customer_id bigint NOT NULL REFERENCES sales.customer,
    -- 受注時点の値を記録する。テリトリーの再編や条件の変更の後は、
    -- 意図的に得意先の現在の値と異なる値になる
    sales_person_id bigint REFERENCES sales.sales_person,
    territory_id bigint NOT NULL REFERENCES sales.sales_territory,
    price_list_id bigint NOT NULL REFERENCES sales.price_list,
    payment_term_code text NOT NULL REFERENCES finance.payment_term,
    bill_to_address_id bigint NOT NULL REFERENCES person.address,
    ship_to_address_id bigint NOT NULL REFERENCES person.address,
    currency_code char(3) NOT NULL REFERENCES sales.currency,
    currency_rate_id bigint REFERENCES sales.currency_rate,                 -- JPY では NULL
    -- 後からレートを訂正しても変わらない
    exchange_rate_to_jpy numeric(18, 6) NOT NULL CHECK (exchange_rate_to_jpy > 0),
    -- ヘッダーの合計は、AW と同じく明細から求めて重複して保持する。
    -- 下流のテストで、ヘッダーと sum(明細) を突き合わせられるようにするためである。
    sub_total numeric(18, 2) NOT NULL DEFAULT 0,   -- 税抜、取引通貨
    tax_amt numeric(18, 2) NOT NULL DEFAULT 0,   -- 見積額。法的に有効な税額は請求書に記載する
    total_due numeric(18, 2) NOT NULL DEFAULT 0,
    comment text,
    CONSTRAINT ck_soh_cancel_reason CHECK ((status = 'CANCELLED') = (cancel_reason_code IS NOT NULL)),
    CONSTRAINT ck_soh_currency_rate CHECK ((currency_code = 'JPY') = (currency_rate_id IS NULL)),
    CONSTRAINT ck_soh_total CHECK (total_due = sub_total + tax_amt)
);
SELECT public.add_audit('sales.sales_order_header');
CREATE INDEX ix_soh_customer ON sales.sales_order_header (customer_id, order_date);
CREATE INDEX ix_soh_status ON sales.sales_order_header (status) WHERE status NOT IN ('CLOSED', 'CANCELLED');
CREATE INDEX ix_soh_updated_at ON sales.sales_order_header (updated_at);
CREATE UNIQUE INDEX ux_soh_purchase_order ON sales.sales_order_header (customer_id, purchase_order_number)
WHERE purchase_order_number IS NOT NULL AND status <> 'CANCELLED';

CREATE TABLE sales.sales_order_detail (
    sales_order_id bigint NOT NULL REFERENCES sales.sales_order_header,
    sales_order_detail_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    line_number integer NOT NULL CHECK (line_number > 0),
    due_date date,
    order_qty numeric(18, 3) NOT NULL CHECK (order_qty > 0),
    shipped_qty numeric(18, 3) NOT NULL DEFAULT 0 CHECK (shipped_qty >= 0),
    cancelled_qty numeric(18, 3) NOT NULL DEFAULT 0 CHECK (cancelled_qty >= 0),
    product_id bigint NOT NULL REFERENCES production.product,
    special_offer_id bigint NOT NULL,
    location_id bigint NOT NULL REFERENCES production.location,        -- 出荷元
    unit_measure_code text NOT NULL REFERENCES production.unit_measure,
    unit_list_price numeric(18, 4) NOT NULL CHECK (unit_list_price >= 0),  -- 受注日時点の価格表の価格
    unit_price numeric(18, 4) NOT NULL CHECK (unit_price >= 0),       -- 交渉後の価格
    unit_price_discount numeric(5, 4) NOT NULL DEFAULT 0 CHECK (unit_price_discount >= 0 AND unit_price_discount < 1),
    line_total numeric(18, 2) NOT NULL,                               -- 税抜
    tax_category_code text NOT NULL REFERENCES sales.tax_category,
    tax_rate numeric(5, 4) NOT NULL,                                -- 受注日時点の値
    line_status text NOT NULL DEFAULT 'OPEN' CHECK (
        line_status IN
        ('OPEN', 'PARTIALLY_SHIPPED', 'SHIPPED', 'CANCELLED')
    ),
    UNIQUE (sales_order_id, line_number),
    FOREIGN KEY (special_offer_id, product_id) REFERENCES sales.special_offer_product,
    CONSTRAINT ck_sod_qty CHECK (shipped_qty + cancelled_qty <= order_qty)
);
SELECT public.add_audit('sales.sales_order_detail');
CREATE INDEX ix_sod_product ON sales.sales_order_detail (product_id);
CREATE INDEX ix_sod_updated_at ON sales.sales_order_detail (updated_at);

-- 追加専用のステータス履歴。どのクライアント (API、バッチ、手動の SQL) がステータスを変更しても
-- 漏れなく記録されるように、トリガーで書き込む。
CREATE TABLE sales.sales_order_status_history (
    sales_order_status_history_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sales_order_id bigint NOT NULL REFERENCES sales.sales_order_header,
    from_status text,
    to_status text NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    changed_by text NOT NULL
);
CREATE INDEX ix_sosh_order ON sales.sales_order_status_history (sales_order_id, changed_at);
CREATE INDEX ix_sosh_changed_at ON sales.sales_order_status_history (changed_at);

CREATE FUNCTION sales.tg_sales_order_status()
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
-- AFTER トリガー: trg_touch_row が監査列を設定した後に実行される。
CREATE TRIGGER trg_sales_order_status
AFTER INSERT OR UPDATE OF status ON sales.sales_order_header
FOR EACH ROW EXECUTE FUNCTION sales.tg_sales_order_status();

-- ==================================================================== 固定値
INSERT INTO sales.currency (currency_code, name, minor_unit) VALUES
    ('JPY', '日本円', 0), ('USD', '米ドル', 2), ('EUR', 'ユーロ', 2),
    ('CNY', '人民元', 2), ('TWD', '新台湾ドル', 2), ('KRW', '韓国ウォン', 0), ('AUD', '豪ドル', 2);

INSERT INTO finance.company VALUES
    (
        'AWJ', 'アドベンチャーワークス・ジャパン株式会社', 'Adventure Works Japan K.K.',
        'T0000000000000', 'JPY', 4, 'Asia/Tokyo'
    );

INSERT INTO sales.tax_category (tax_category_code, name) VALUES
    ('STANDARD', '標準税率'), ('REDUCED', '軽減税率'), ('EXEMPT', '非課税'), ('EXPORT', '輸出免税');

INSERT INTO sales.sales_tax_rate (tax_category_code, start_date, end_date, tax_rate) VALUES
    ('STANDARD', '2014-04-01', '2019-09-30', 0.08),
    ('STANDARD', '2019-10-01', NULL, 0.10),
    ('REDUCED', '2014-04-01', '2019-09-30', 0.08),
    ('REDUCED', '2019-10-01', NULL, 0.08),
    ('EXEMPT', '1989-04-01', NULL, 0.00),
    ('EXPORT', '1989-04-01', NULL, 0.00);

INSERT INTO
    sales.special_offer (special_offer_code, description, discount_pct, type, category, start_date, end_date)
VALUES
    ('NO_DISCOUNT', '特売なし', 0, 'No Discount', 'No Discount', '2000-01-01', '2099-12-31');

INSERT INTO
    finance.payment_term (
        payment_term_code, name, billing_method, closing_day, payment_month_offset, payment_day, net_days
    )
VALUES
    ('EOM_NEXT_EOM', '月末締め翌月末払い', 'PERIODIC', 31, 1, 31, NULL),
    ('D20_NEXT_D10', '20日締め翌月10日払い', 'PERIODIC', 20, 1, 10, NULL),
    ('EOM_NEXT2_D10', '月末締め翌々月10日払い', 'PERIODIC', 31, 2, 10, NULL),
    ('NET30', '都度請求 Net 30', 'PER_SHIPMENT', NULL, 0, NULL, 30),
    ('PREPAID', '前払い', 'PER_SHIPMENT', NULL, 0, NULL, 0);

-- 2020年度から2032年度までの会計期間 (4月開始、3月決算)。
INSERT INTO finance.fiscal_period (fiscal_year, fiscal_period, start_date, end_date)
SELECT
    fy,
    p,
    (make_date(fy, 4, 1) + make_interval(months => p - 1))::date,
    (make_date(fy, 4, 1) + make_interval(months => p) - interval '1 day')::date
FROM generate_series(2020, 2032) AS fy, generate_series(1, 12) AS p;
