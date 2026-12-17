-- =============================================================================
-- V3: Master data
--   Lineage from AdventureWorks:
--     Sales.SalesTerritory          -> mdm.sales_territory
--     HumanResources.Employee,
--     Sales.SalesPerson             -> mdm.employee
--     Sales.SalesTerritoryHistory   -> mdm.sales_territory_assignment
--     Sales.Customer, Sales.Store   -> mdm.customer
--     Person.Address,
--     Person.BusinessEntityAddress  -> mdm.customer_site
--     Production.ProductCategory    -> mdm.product_category
--     Production.ProductSubcategory -> mdm.product_subcategory
--     Production.Product            -> mdm.product
--     Production.ProductCostHistory -> mdm.product_cost_history
--     Production.ProductListPriceHistory -> mdm.price_list / mdm.price_list_item
--     Production.Location           -> mdm.warehouse
--
-- Modelling intent:
--   * Every table has a surrogate key (<entity>_id, bigint identity) used for
--     FKs, and a business key (<entity>_code / sku) that is stable, unique and
--     exposed by the API. Downstream models should key on the business key.
--   * Most masters are overwritten in place, as in real ERPs. Building SCD2
--     dimensions therefore requires CDC (or snapshots), which is the point.
--   * A few masters are natively effective-dated (price, cost, territory
--     assignment) so that "as-of" joins can be practised as well.
-- =============================================================================

-- ------------------------------------------------------------ organisation
CREATE TABLE mdm.sales_territory (
    sales_territory_id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    territory_code       text NOT NULL UNIQUE,
    name                 text NOT NULL,
    territory_group      text NOT NULL,                 -- 国内営業本部 / 海外営業部 (AW: Group)
    parent_territory_id  bigint REFERENCES mdm.sales_territory,   -- ragged hierarchy
    is_active            boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('mdm.sales_territory');

CREATE TABLE mdm.employee (
    employee_id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    employee_code        text NOT NULL UNIQUE,
    family_name          text NOT NULL,
    given_name           text NOT NULL,
    family_name_kana     text,
    given_name_kana      text,
    email                text NOT NULL UNIQUE,
    idp_subject          text UNIQUE,                   -- OIDC "sub" claim; links IdP user to employee
    department           text NOT NULL,
    job_title            text NOT NULL,
    manager_employee_id  bigint REFERENCES mdm.employee,   -- parent-child hierarchy
    hire_date            date NOT NULL,
    termination_date     date,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    CONSTRAINT ck_employee_dates CHECK (termination_date IS NULL OR termination_date >= hire_date)
);
SELECT ref.attach_touch_trigger('mdm.employee');
COMMENT ON COLUMN mdm.employee.email IS 'PII. Mask or tokenise downstream.';

-- Effective-dated: which territory a sales rep covers, and their quota.
CREATE TABLE mdm.sales_territory_assignment (
    employee_id          bigint NOT NULL REFERENCES mdm.employee,
    sales_territory_id   bigint NOT NULL REFERENCES mdm.sales_territory,
    valid_from           date   NOT NULL,
    valid_to             date,                              -- exclusive
    annual_quota_jpy     numeric(18,0),
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (employee_id, valid_from),
    CONSTRAINT ck_sta_period CHECK (valid_to IS NULL OR valid_to > valid_from)
);
SELECT ref.attach_touch_trigger('mdm.sales_territory_assignment');

CREATE TABLE mdm.warehouse (
    warehouse_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    warehouse_code  text NOT NULL UNIQUE,
    name            text NOT NULL,
    country_code    char(2) NOT NULL,
    region_code     text    NOT NULL,
    is_active       boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    FOREIGN KEY (country_code, region_code) REFERENCES ref.region
);
SELECT ref.attach_touch_trigger('mdm.warehouse');

-- ----------------------------------------------------------------- product
CREATE TABLE mdm.product_category (
    product_category_id  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    category_code        text NOT NULL UNIQUE,
    name                 text NOT NULL,
    name_en              text NOT NULL,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('mdm.product_category');

CREATE TABLE mdm.product_subcategory (
    product_subcategory_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    subcategory_code       text NOT NULL UNIQUE,
    product_category_id    bigint NOT NULL REFERENCES mdm.product_category,
    name                   text NOT NULL,
    name_en                text NOT NULL,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('mdm.product_subcategory');

CREATE TABLE mdm.product (
    product_id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sku                    text NOT NULL UNIQUE,
    jan_code               char(13) UNIQUE,                     -- GTIN-13
    name                   text NOT NULL,
    name_en                text NOT NULL,
    product_subcategory_id bigint NOT NULL REFERENCES mdm.product_subcategory,
    product_line           text CHECK (product_line IN ('ROAD', 'MOUNTAIN', 'TOURING', 'STANDARD')),
    color                  text,
    size                   text,
    weight_kg              numeric(8,3),
    uom_code               text NOT NULL REFERENCES ref.unit_of_measure,
    tax_category_code      text NOT NULL REFERENCES ref.tax_category,
    list_price_jpy         numeric(18,0) NOT NULL CHECK (list_price_jpy >= 0),  -- current 希望小売価格 (overwritten)
    standard_cost_jpy      numeric(18,2) NOT NULL CHECK (standard_cost_jpy >= 0), -- current (overwritten)
    sell_start_date        date NOT NULL,
    sell_end_date          date,
    discontinued_date      date,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('mdm.product');

CREATE TABLE mdm.product_cost_history (
    product_id         bigint NOT NULL REFERENCES mdm.product,
    valid_from         date   NOT NULL,
    valid_to           date,
    standard_cost_jpy  numeric(18,2) NOT NULL CHECK (standard_cost_jpy >= 0),
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (product_id, valid_from),
    CONSTRAINT ck_pch_period CHECK (valid_to IS NULL OR valid_to > valid_from)
);
SELECT ref.attach_touch_trigger('mdm.product_cost_history');

-- ------------------------------------------------------------------ pricing
-- 価格表 (price list). Customers are assigned one price list; lines carry
-- effective-dated unit prices (AW ProductListPriceHistory, generalised).
CREATE TABLE mdm.price_list (
    price_list_id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    price_list_code text NOT NULL UNIQUE,
    name            text NOT NULL,
    currency_code   char(3) NOT NULL REFERENCES ref.currency,
    is_active       boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL
);
SELECT ref.attach_touch_trigger('mdm.price_list');

CREATE TABLE mdm.price_list_item (
    price_list_id  bigint NOT NULL REFERENCES mdm.price_list,
    product_id     bigint NOT NULL REFERENCES mdm.product,
    valid_from     date   NOT NULL,
    valid_to       date,                                       -- exclusive
    unit_price     numeric(18,4) NOT NULL CHECK (unit_price >= 0),  -- 仕切価格, excl. tax
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (price_list_id, product_id, valid_from),
    CONSTRAINT ck_pli_period CHECK (valid_to IS NULL OR valid_to > valid_from)
);
SELECT ref.attach_touch_trigger('mdm.price_list_item');

-- ----------------------------------------------------------------- customer
CREATE TABLE mdm.customer (
    customer_id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    customer_code             text NOT NULL UNIQUE,
    name                      text NOT NULL,
    name_kana                 text,
    corporate_number          char(13) UNIQUE,      -- 法人番号; the de-facto golden key for MDM / 名寄せ
    customer_segment          text NOT NULL CHECK (customer_segment IN
                                ('MASS_RETAILER',     -- 量販店
                                 'SPECIALTY_DEALER',  -- 専門店
                                 'ECOMMERCE',         -- EC 事業者
                                 'CORPORATE',         -- 法人直販 (シェアサイクル事業者等)
                                 'OVERSEAS_DISTRIBUTOR')),
    parent_customer_id        bigint REFERENCES mdm.customer,   -- 企業グループ (customer hierarchy)
    sales_territory_id        bigint NOT NULL REFERENCES mdm.sales_territory,
    account_manager_id        bigint REFERENCES mdm.employee,
    price_list_id             bigint NOT NULL REFERENCES mdm.price_list,
    payment_term_code         text NOT NULL REFERENCES ref.payment_term,
    currency_code             char(3) NOT NULL REFERENCES ref.currency,
    tax_treatment             text NOT NULL DEFAULT 'DOMESTIC' CHECK (tax_treatment IN ('DOMESTIC', 'EXPORT')),
    credit_limit_jpy          numeric(18,0) NOT NULL DEFAULT 0 CHECK (credit_limit_jpy >= 0),  -- 与信限度額
    credit_status             text NOT NULL DEFAULT 'ACTIVE' CHECK (credit_status IN ('ACTIVE', 'ON_HOLD', 'BLOCKED')),
    invoice_delivery_method   text NOT NULL DEFAULT 'EMAIL' CHECK (invoice_delivery_method IN ('EDI', 'EMAIL', 'POST', 'PORTAL')),
    onboarded_on              date NOT NULL,
    is_active                 boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    CONSTRAINT ck_customer_not_own_parent CHECK (parent_customer_id IS DISTINCT FROM customer_id)
);
SELECT ref.attach_touch_trigger('mdm.customer');
CREATE INDEX ix_customer_territory ON mdm.customer (sales_territory_id);
CREATE INDEX ix_customer_updated_at ON mdm.customer (updated_at);

CREATE TABLE mdm.customer_site (
    customer_site_id  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    customer_id       bigint NOT NULL REFERENCES mdm.customer,
    site_code         text NOT NULL,
    site_usage        text NOT NULL CHECK (site_usage IN ('BILL_TO', 'SHIP_TO', 'BOTH')),
    name              text NOT NULL,
    postal_code       text,
    country_code      char(2) NOT NULL,
    region_code       text NOT NULL,
    city              text NOT NULL,
    address_line1     text NOT NULL,
    address_line2     text,
    phone             text,
    contact_name      text,
    contact_email     text,
    is_active         boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    UNIQUE (customer_id, site_code),
    FOREIGN KEY (country_code, region_code) REFERENCES ref.region
);
SELECT ref.attach_touch_trigger('mdm.customer_site');
COMMENT ON COLUMN mdm.customer_site.contact_name  IS 'PII.';
COMMENT ON COLUMN mdm.customer_site.contact_email IS 'PII.';
COMMENT ON COLUMN mdm.customer_site.phone         IS 'PII.';

-- 振込名義 (payer name as it appears on bank statements, half-width kana).
-- Receipts are matched to customers through these aliases; unmatched names
-- are a realistic source of "unidentified cash".
CREATE TABLE mdm.customer_payer_alias (
    customer_id   bigint NOT NULL REFERENCES mdm.customer,
    payer_name    text   NOT NULL,
    created_at timestamptz NOT NULL, created_by text NOT NULL,
    updated_at timestamptz NOT NULL, updated_by text NOT NULL, row_version integer NOT NULL,
    PRIMARY KEY (customer_id, payer_name)
);
SELECT ref.attach_touch_trigger('mdm.customer_payer_alias');
CREATE INDEX ix_payer_alias_name ON mdm.customer_payer_alias (payer_name);
