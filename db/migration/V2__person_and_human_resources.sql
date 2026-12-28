-- =============================================================================
-- V2: AdventureWorks の Person と HumanResources
--
-- ビジネスエンティティは、住所と連絡先を持つもの、つまり店舗または人である。
-- person.person と sales.store は、そのキーを共有する。
-- 従業員は人の一種であり、営業担当者は従業員の一種である。
--
-- 業務キー (address_code、employee_number など) は、AdventureWorks にない追加の列である。
-- サロゲートキーは環境を再構築すると変わるが、業務キーは変わらない。
-- 履歴テーブルの期間 (start_date / end_date) は、AdventureWorks と同じく終了日を含む。
-- NULL は、終了日が決まっていないことを表す。
-- =============================================================================
SELECT set_config('app.principal', 'migration', TRUE);

-- -------------------------------------------------------------------- 地域
CREATE TABLE person.country_region (
    country_region_code char(2) PRIMARY KEY,   -- ISO 3166-1 alpha-2
    name text NOT NULL UNIQUE,
    name_en text NOT NULL
);
SELECT public.add_audit('person.country_region');

CREATE TABLE person.state_province (
    state_province_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    state_province_code text NOT NULL,         -- JP は JIS X 0401、それ以外は ISO 3166-2 の後半部分
    country_region_code char(2) NOT NULL REFERENCES person.country_region,
    name text NOT NULL,
    name_en text NOT NULL,
    area_name text,                     -- 地方区分 (関東、近畿など)。自然な階層の 1 つである
    territory_id bigint NOT NULL,         -- 販売テリトリー。外部キーは V4 で追加する
    UNIQUE (country_region_code, state_province_code)
);
SELECT public.add_audit('person.state_province');

-- ------------------------------------------------------------------ 関係者
CREATE TABLE person.business_entity (
    business_entity_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY
);
SELECT public.add_audit('person.business_entity');

CREATE TABLE person.person (
    business_entity_id bigint PRIMARY KEY REFERENCES person.business_entity,
    person_type char(2) NOT NULL CHECK (person_type IN ('SC', 'EM', 'SP')),  -- 店舗の連絡先 / 従業員 / 営業担当者
    last_name text NOT NULL,
    first_name text NOT NULL,
    last_name_kana text,
    first_name_kana text
);
SELECT public.add_audit('person.person');

CREATE TABLE person.email_address (
    business_entity_id bigint NOT NULL REFERENCES person.person,
    email_address_id bigint GENERATED ALWAYS AS IDENTITY,
    email_address text NOT NULL,
    PRIMARY KEY (business_entity_id, email_address_id)
);
SELECT public.add_audit('person.email_address');

CREATE TABLE person.phone_number_type (
    phone_number_type_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL UNIQUE
);
SELECT public.add_audit('person.phone_number_type');

CREATE TABLE person.person_phone (
    business_entity_id bigint NOT NULL REFERENCES person.person,
    phone_number text NOT NULL,
    phone_number_type_id bigint NOT NULL REFERENCES person.phone_number_type,
    PRIMARY KEY (business_entity_id, phone_number, phone_number_type_id)
);
SELECT public.add_audit('person.person_phone');

CREATE TABLE person.contact_type (
    contact_type_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL UNIQUE
);
SELECT public.add_audit('person.contact_type');

-- 店舗の担当者。
CREATE TABLE person.business_entity_contact (
    business_entity_id bigint NOT NULL REFERENCES person.business_entity,
    person_id bigint NOT NULL REFERENCES person.person,
    contact_type_id bigint NOT NULL REFERENCES person.contact_type,
    PRIMARY KEY (business_entity_id, person_id, contact_type_id)
);
SELECT public.add_audit('person.business_entity_contact');

-- -------------------------------------------------------------------- 住所
CREATE TABLE person.address (
    address_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    address_code text NOT NULL UNIQUE,
    address_name text NOT NULL,            -- 宛名 (本社経理部、物流センターなど)
    address_line1 text NOT NULL,
    address_line2 text,
    city text NOT NULL,
    state_province_id bigint NOT NULL REFERENCES person.state_province,
    postal_code text                      -- 海外の一部の住所では NULL
);
SELECT public.add_audit('person.address');

CREATE TABLE person.address_type (
    address_type_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL UNIQUE
);
SELECT public.add_audit('person.address_type');

-- 1 つの住所を複数の用途に使用できる。用途ごとに 1 行とする。
CREATE TABLE person.business_entity_address (
    business_entity_id bigint NOT NULL REFERENCES person.business_entity,
    address_id bigint NOT NULL REFERENCES person.address,
    address_type_id bigint NOT NULL REFERENCES person.address_type,
    PRIMARY KEY (business_entity_id, address_id, address_type_id)
);
SELECT public.add_audit('person.business_entity_address');

COMMENT ON TABLE person.person IS '個人情報 (PII)。下流ではマスキングまたはトークン化する。';
COMMENT ON TABLE person.email_address IS '個人情報 (PII)。下流ではマスキングまたはトークン化する。';
COMMENT ON TABLE person.person_phone IS '個人情報 (PII)。下流ではマスキングまたはトークン化する。';

-- -------------------------------------------------------------------- 人事
CREATE TABLE human_resources.employee (
    business_entity_id bigint PRIMARY KEY REFERENCES person.person,
    employee_number text NOT NULL UNIQUE,
    login_id text UNIQUE,             -- OIDC の "sub" クレーム。IdP のユーザーと対応付けるまでは NULL
    manager_id bigint REFERENCES human_resources.employee,   -- AW では OrganizationNode (hierarchyid)
    job_title text NOT NULL,
    hire_date date NOT NULL,
    current_flag boolean NOT NULL DEFAULT TRUE
);
SELECT public.add_audit('human_resources.employee');

CREATE TABLE human_resources.department (
    department_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL UNIQUE,
    group_name text NOT NULL
);
SELECT public.add_audit('human_resources.department');

CREATE TABLE human_resources.employee_department_history (
    business_entity_id bigint NOT NULL REFERENCES human_resources.employee,
    department_id bigint NOT NULL REFERENCES human_resources.department,
    start_date date NOT NULL,
    end_date date,
    PRIMARY KEY (business_entity_id, start_date, department_id),
    CONSTRAINT ck_edh_period CHECK (end_date IS NULL OR end_date >= start_date)
);
SELECT public.add_audit('human_resources.employee_department_history');

-- ==================================================================== 固定値
INSERT INTO person.country_region (country_region_code, name, name_en) VALUES
    ('JP', '日本', 'Japan'), ('US', 'アメリカ合衆国', 'United States'),
    ('CN', '中国', 'China'), ('TW', '台湾', 'Taiwan'), ('KR', '韓国', 'Republic of Korea'),
    ('AU', 'オーストラリア', 'Australia'), ('DE', 'ドイツ', 'Germany');

INSERT INTO person.address_type (name) VALUES ('Billing'), ('Shipping');
INSERT INTO person.phone_number_type (name) VALUES ('Cell'), ('Work');
INSERT INTO person.contact_type (name) VALUES
    ('Accounting Manager'), ('Order Administrator'), ('Owner'), ('Purchasing Manager');
