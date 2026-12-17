-- =============================================================================
-- V2: Reference data
--   Derived from AdventureWorks (Person.CountryRegion, Person.StateProvince,
--   Sales.Currency, Sales.CurrencyRate, Production.UnitMeasure) and localised
--   for a Japanese mid-market company. See NOTICE.md for licence attribution.
-- =============================================================================

-- ---------------------------------------------------------------- legal entity
CREATE TABLE ref.company (
    company_code                text PRIMARY KEY,
    legal_name                  text NOT NULL,
    legal_name_en               text NOT NULL,
    invoice_registration_number text NOT NULL,      -- 適格請求書発行事業者登録番号 (T + 13 digits)
    functional_currency_code    char(3) NOT NULL,
    fiscal_year_start_month     smallint NOT NULL CHECK (fiscal_year_start_month BETWEEN 1 AND 12),
    business_time_zone          text NOT NULL,      -- business dates are interpreted in this zone
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    CONSTRAINT ck_company_invoice_regno CHECK (invoice_registration_number ~ '^T[0-9]{13}$')
);
SELECT ref.attach_touch_trigger('ref.company');

-- -------------------------------------------------------------------- currency
CREATE TABLE ref.currency (
    currency_code  char(3) PRIMARY KEY,               -- ISO 4217
    name           text NOT NULL,
    minor_unit     smallint NOT NULL CHECK (minor_unit BETWEEN 0 AND 4),  -- JPY = 0
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('ref.currency');

-- Daily rate to functional currency (JPY). One row per currency per day: an
-- effective-dated table that downstream joins "as of" the transaction date.
CREATE TABLE ref.exchange_rate (
    currency_code  char(3) NOT NULL REFERENCES ref.currency,
    rate_date      date    NOT NULL,
    rate_to_jpy    numeric(18,6) NOT NULL CHECK (rate_to_jpy > 0),  -- TTM (仲値)
    source         text NOT NULL DEFAULT 'SIMULATOR',
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (currency_code, rate_date)
);
SELECT ref.attach_touch_trigger('ref.exchange_rate');

-- -------------------------------------------------------------- consumption tax
-- 消費税. Rates are effective-dated (the 2019-10-01 change from 8% to 10% /
-- reduced 8% is the canonical example of why tax must not be a constant).
CREATE TABLE ref.tax_category (
    tax_category_code text PRIMARY KEY,   -- STANDARD / REDUCED / EXEMPT / EXPORT
    name              text NOT NULL,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('ref.tax_category');

CREATE TABLE ref.tax_rate (
    tax_category_code text    NOT NULL REFERENCES ref.tax_category,
    valid_from        date    NOT NULL,
    valid_to          date,                                   -- exclusive; NULL = open
    rate              numeric(5,4) NOT NULL CHECK (rate >= 0 AND rate < 1),
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (tax_category_code, valid_from),
    CONSTRAINT ck_tax_rate_period CHECK (valid_to IS NULL OR valid_to > valid_from)
);
SELECT ref.attach_touch_trigger('ref.tax_rate');

-- --------------------------------------------------------------- geography
CREATE TABLE ref.country (
    country_code char(2) PRIMARY KEY,   -- ISO 3166-1 alpha-2
    name         text NOT NULL,
    name_en      text NOT NULL,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('ref.country');

CREATE TABLE ref.region (
    country_code char(2) NOT NULL REFERENCES ref.country,
    region_code  text    NOT NULL,        -- JIS X 0401 for JP, ISO 3166-2 suffix otherwise
    name         text    NOT NULL,
    name_en      text    NOT NULL,
    area_name    text,                    -- 地方区分 (関東, 近畿 ...), a natural hierarchy level
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (country_code, region_code)
);
SELECT ref.attach_touch_trigger('ref.region');

-- ----------------------------------------------------------- unit of measure
CREATE TABLE ref.unit_of_measure (
    uom_code text PRIMARY KEY,
    name     text NOT NULL,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('ref.unit_of_measure');

-- ------------------------------------------------------------ payment terms
-- Japanese B2B terms are expressed as closing day + payment month offset + day
-- (e.g. 月末締め翌月末払い = closing 31, +1 month, day 31).
CREATE TABLE ref.payment_term (
    payment_term_code     text PRIMARY KEY,
    name                  text NOT NULL,
    billing_method        text NOT NULL CHECK (billing_method IN ('PERIODIC', 'PER_SHIPMENT')),
    closing_day           smallint CHECK (closing_day BETWEEN 1 AND 31),   -- 31 = month end; NULL for PER_SHIPMENT
    payment_month_offset  smallint NOT NULL CHECK (payment_month_offset BETWEEN 0 AND 6),
    payment_day           smallint CHECK (payment_day BETWEEN 1 AND 31),   -- 31 = month end
    net_days              smallint CHECK (net_days >= 0),                  -- for PER_SHIPMENT (e.g. Net 30)
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    CONSTRAINT ck_payment_term_shape CHECK (
        (billing_method = 'PERIODIC'     AND closing_day IS NOT NULL AND payment_day IS NOT NULL)
     OR (billing_method = 'PER_SHIPMENT' AND net_days IS NOT NULL)
    )
);
SELECT ref.attach_touch_trigger('ref.payment_term');

-- ---------------------------------------------------------- fiscal calendar
-- Accounting periods with an open/closed flag. Once a period is CLOSED,
-- corrections are posted into the next open period: this is what produces
-- "late arriving" adjustments that downstream models must handle.
CREATE TABLE ref.fiscal_period (
    fiscal_year   smallint NOT NULL,          -- FY2026 = 2026-04-01 .. 2027-03-31
    fiscal_period smallint NOT NULL CHECK (fiscal_period BETWEEN 1 AND 12),
    start_date    date NOT NULL,
    end_date      date NOT NULL,              -- inclusive
    status        text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    closed_at     timestamptz,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (fiscal_year, fiscal_period),
    UNIQUE (start_date),
    CONSTRAINT ck_fiscal_period_dates CHECK (end_date >= start_date)
);
SELECT ref.attach_touch_trigger('ref.fiscal_period');

-- ============================================================== seed values
SET LOCAL app.principal = 'migration';

INSERT INTO ref.company VALUES
  ('AWJ', 'アドベンチャーワークス・ジャパン株式会社', 'Adventure Works Japan K.K.',
   'T0000000000000', 'JPY', 4, 'Asia/Tokyo');

INSERT INTO ref.currency (currency_code, name, minor_unit) VALUES
  ('JPY', '日本円', 0), ('USD', '米ドル', 2), ('EUR', 'ユーロ', 2),
  ('CNY', '人民元', 2), ('TWD', '新台湾ドル', 2), ('KRW', '韓国ウォン', 0), ('AUD', '豪ドル', 2);

INSERT INTO ref.tax_category (tax_category_code, name) VALUES
  ('STANDARD', '標準税率'), ('REDUCED', '軽減税率'), ('EXEMPT', '非課税'), ('EXPORT', '輸出免税');

INSERT INTO ref.tax_rate (tax_category_code, valid_from, valid_to, rate) VALUES
  ('STANDARD', '2014-04-01', '2019-10-01', 0.08),
  ('STANDARD', '2019-10-01', NULL,         0.10),
  ('REDUCED',  '2014-04-01', '2019-10-01', 0.08),
  ('REDUCED',  '2019-10-01', NULL,         0.08),
  ('EXEMPT',   '1989-04-01', NULL,         0.00),
  ('EXPORT',   '1989-04-01', NULL,         0.00);

INSERT INTO ref.country (country_code, name, name_en) VALUES
  ('JP', '日本', 'Japan'), ('US', 'アメリカ合衆国', 'United States'),
  ('CN', '中国', 'China'), ('TW', '台湾', 'Taiwan'), ('KR', '韓国', 'Republic of Korea'),
  ('AU', 'オーストラリア', 'Australia'), ('DE', 'ドイツ', 'Germany');

INSERT INTO ref.region (country_code, region_code, name, name_en, area_name) VALUES
  ('JP','01','北海道','Hokkaido','北海道'),
  ('JP','02','青森県','Aomori','東北'),('JP','03','岩手県','Iwate','東北'),('JP','04','宮城県','Miyagi','東北'),
  ('JP','05','秋田県','Akita','東北'),('JP','06','山形県','Yamagata','東北'),('JP','07','福島県','Fukushima','東北'),
  ('JP','08','茨城県','Ibaraki','関東'),('JP','09','栃木県','Tochigi','関東'),('JP','10','群馬県','Gunma','関東'),
  ('JP','11','埼玉県','Saitama','関東'),('JP','12','千葉県','Chiba','関東'),('JP','13','東京都','Tokyo','関東'),
  ('JP','14','神奈川県','Kanagawa','関東'),
  ('JP','15','新潟県','Niigata','中部'),('JP','16','富山県','Toyama','中部'),('JP','17','石川県','Ishikawa','中部'),
  ('JP','18','福井県','Fukui','中部'),('JP','19','山梨県','Yamanashi','中部'),('JP','20','長野県','Nagano','中部'),
  ('JP','21','岐阜県','Gifu','中部'),('JP','22','静岡県','Shizuoka','中部'),('JP','23','愛知県','Aichi','中部'),
  ('JP','24','三重県','Mie','近畿'),('JP','25','滋賀県','Shiga','近畿'),('JP','26','京都府','Kyoto','近畿'),
  ('JP','27','大阪府','Osaka','近畿'),('JP','28','兵庫県','Hyogo','近畿'),('JP','29','奈良県','Nara','近畿'),
  ('JP','30','和歌山県','Wakayama','近畿'),
  ('JP','31','鳥取県','Tottori','中国'),('JP','32','島根県','Shimane','中国'),('JP','33','岡山県','Okayama','中国'),
  ('JP','34','広島県','Hiroshima','中国'),('JP','35','山口県','Yamaguchi','中国'),
  ('JP','36','徳島県','Tokushima','四国'),('JP','37','香川県','Kagawa','四国'),('JP','38','愛媛県','Ehime','四国'),
  ('JP','39','高知県','Kochi','四国'),
  ('JP','40','福岡県','Fukuoka','九州・沖縄'),('JP','41','佐賀県','Saga','九州・沖縄'),('JP','42','長崎県','Nagasaki','九州・沖縄'),
  ('JP','43','熊本県','Kumamoto','九州・沖縄'),('JP','44','大分県','Oita','九州・沖縄'),('JP','45','宮崎県','Miyazaki','九州・沖縄'),
  ('JP','46','鹿児島県','Kagoshima','九州・沖縄'),('JP','47','沖縄県','Okinawa','九州・沖縄'),
  ('US','CA','カリフォルニア州','California',NULL),('US','WA','ワシントン州','Washington',NULL),
  ('TW','TPE','台北市','Taipei',NULL),('AU','NSW','ニューサウスウェールズ州','New South Wales',NULL);

INSERT INTO ref.unit_of_measure (uom_code, name) VALUES
  ('EA', '個'), ('SET', 'セット'), ('BOX', '箱'), ('PR', '足/組');

INSERT INTO ref.payment_term (payment_term_code, name, billing_method, closing_day, payment_month_offset, payment_day, net_days) VALUES
  ('EOM_NEXT_EOM', '月末締め翌月末払い',   'PERIODIC',     31, 1, 31, NULL),
  ('D20_NEXT_D10', '20日締め翌月10日払い', 'PERIODIC',     20, 1, 10, NULL),
  ('EOM_NEXT2_D10','月末締め翌々月10日払い','PERIODIC',     31, 2, 10, NULL),
  ('NET30',        '都度請求 Net 30',      'PER_SHIPMENT', NULL, 0, NULL, 30),
  ('PREPAID',      '前払い',               'PER_SHIPMENT', NULL, 0, NULL, 0);

-- Fiscal periods FY2020..FY2032 (April start, i.e. 3月決算).
INSERT INTO ref.fiscal_period (fiscal_year, fiscal_period, start_date, end_date)
SELECT fy, p,
       (make_date(fy, 4, 1) + make_interval(months => p - 1))::date,
       (make_date(fy, 4, 1) + make_interval(months => p) - interval '1 day')::date
FROM generate_series(2020, 2032) AS fy, generate_series(1, 12) AS p;
