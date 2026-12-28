-- =============================================================================
-- V3: AdventureWorks の Production と Purchasing (受注から入金までに使用する範囲)
--
--   * product.list_price と standard_cost は現在の値であり、上書きする。
--     *_history テーブルにはすべての値を期間とともに保持し、as-of 結合を練習できるようにする。
--   * 金額は機能通貨 (JPY) で表す。
-- =============================================================================
SELECT set_config('app.principal', 'migration', TRUE);

CREATE TABLE production.unit_measure (
    unit_measure_code text PRIMARY KEY,
    name text NOT NULL UNIQUE
);
SELECT public.add_audit('production.unit_measure');

CREATE TABLE production.location (                       -- 物流センター
    location_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    location_code text NOT NULL UNIQUE,
    name text NOT NULL UNIQUE,
    state_province_id bigint NOT NULL REFERENCES person.state_province
);
SELECT public.add_audit('production.location');

CREATE TABLE production.product_category (
    product_category_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    category_code text NOT NULL UNIQUE,
    name text NOT NULL UNIQUE,
    name_en text NOT NULL
);
SELECT public.add_audit('production.product_category');

CREATE TABLE production.product_subcategory (
    product_subcategory_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_category_id bigint NOT NULL REFERENCES production.product_category,
    subcategory_code text NOT NULL UNIQUE,
    name text NOT NULL UNIQUE,
    name_en text NOT NULL
);
SELECT public.add_audit('production.product_subcategory');

CREATE TABLE production.product_model (                  -- 例: Road-150。色違いとサイズ違いは商品として扱う
    product_model_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_model_code text NOT NULL UNIQUE,
    name text NOT NULL,
    name_en text NOT NULL
);
SELECT public.add_audit('production.product_model');

CREATE TABLE production.product (
    product_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL,
    name_en text NOT NULL,
    product_number text NOT NULL UNIQUE,                 -- SKU
    jan_code char(13) UNIQUE,                      -- GTIN-13
    color text,
    standard_cost numeric(18, 2) NOT NULL CHECK (standard_cost >= 0),
    list_price numeric(18, 0) NOT NULL CHECK (list_price >= 0),    -- 希望小売価格
    size text,
    size_unit_measure_code text REFERENCES production.unit_measure,
    weight_unit_measure_code text REFERENCES production.unit_measure,
    weight numeric(8, 3) CHECK (weight > 0),
    unit_measure_code text NOT NULL REFERENCES production.unit_measure,  -- 販売単位
    tax_category_code text NOT NULL,                        -- 外部キーは V4 で追加する
    product_line char(1) CHECK (product_line IN ('R', 'M', 'T', 'S')),  -- Road, Mountain, Touring, Standard
    class char(1) CHECK (class IN ('H', 'M', 'L')),              -- High, Medium, Low
    style char(1) CHECK (style IN ('W', 'M', 'U')),              -- Womens, Mens, Universal
    product_subcategory_id bigint NOT NULL REFERENCES production.product_subcategory,
    product_model_id bigint REFERENCES production.product_model,
    sell_start_date date NOT NULL,
    sell_end_date date,                                 -- 販売の最終日
    discontinued_date date,
    CONSTRAINT ck_product_sell_end CHECK (sell_end_date IS NULL OR sell_end_date >= sell_start_date),
    CONSTRAINT ck_product_weight_unit CHECK (weight IS NULL OR weight_unit_measure_code IS NOT NULL)
);
SELECT public.add_audit('production.product');

CREATE TABLE production.product_cost_history (
    product_id bigint NOT NULL REFERENCES production.product,
    start_date date NOT NULL,
    end_date date,
    standard_cost numeric(18, 2) NOT NULL CHECK (standard_cost >= 0),
    PRIMARY KEY (product_id, start_date),
    CONSTRAINT ck_pch_period CHECK (end_date IS NULL OR end_date >= start_date)
);
SELECT public.add_audit('production.product_cost_history');

CREATE TABLE production.product_list_price_history (
    product_id bigint NOT NULL REFERENCES production.product,
    start_date date NOT NULL,
    end_date date,
    list_price numeric(18, 0) NOT NULL CHECK (list_price >= 0),
    PRIMARY KEY (product_id, start_date),
    CONSTRAINT ck_plph_period CHECK (end_date IS NULL OR end_date >= start_date)
);
SELECT public.add_audit('production.product_list_price_history');

CREATE TABLE purchasing.ship_method (
    ship_method_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ship_method_code text NOT NULL UNIQUE,
    name text NOT NULL UNIQUE
);
SELECT public.add_audit('purchasing.ship_method');

-- ==================================================================== 固定値
INSERT INTO production.unit_measure (unit_measure_code, name) VALUES
    ('EA', '個'), ('SET', 'セット'), ('BOX', '箱'), ('PR', '足/組'), ('CM', 'センチメートル'), ('KG', 'キログラム');

INSERT INTO purchasing.ship_method (ship_method_code, name) VALUES
    ('CARRIER_A', '運送会社 A'), ('CARRIER_B', '運送会社 B'), ('CARRIER_C', '運送会社 C'),
    ('OWN_FLEET', '自社便'), ('FORWARDER', '海上輸送 (フォワーダー)');
