-- =============================================================================
-- Small hand-written sample (3 customers, 6 products) used by the SQL smoke
-- test. Requires bootstrap_org.sql. Not needed when running the simulator.
-- =============================================================================
BEGIN;
SELECT set_config('app.principal', 'seed', TRUE);

INSERT INTO production.product_model (product_model_code, name, name_en) VALUES
    ('BK-R150', 'ロード 150', 'Road-150'), ('BK-M100', 'マウンテン 100', 'Mountain-100');

INSERT INTO
    production.product (
        product_number, jan_code, name, name_en, product_subcategory_id, product_model_id, product_line,
        class, style, color, size, size_unit_measure_code, unit_measure_code, tax_category_code,
        list_price, standard_cost, sell_start_date
    )
SELECT
    v.number,
    v.jan,
    v.n,
    v.ne,
    s.product_subcategory_id,
    m.product_model_id,
    v.line,
    v.class,
    v.style,
    v.color,
    v.size,
    v.size_unit,
    'EA' AS unit_measure_code,
    v.tax,
    v.lp,
    v.cost,
    '2024-04-01' AS sell_start_date
FROM (
    VALUES
        (
            'BK-R93R-56',
            '4900000000017',
            'ロード 150 レッド 56',
            'Road-150 Red, 56',
            'ROAD_BIKES',
            'BK-R150',
            'R',
            'H',
            'U',
            'Red',
            '56',
            'CM',
            'STANDARD',
            398000,
            215000.00
        ),
        (
            'BK-M82B-44',
            '4900000000024',
            'マウンテン 100 ブラック 44',
            'Mountain-100 Black, 44',
            'MOUNTAIN_BIKES',
            'BK-M100',
            'M',
            'H',
            'U',
            'Black',
            '44',
            'CM',
            'STANDARD',
            368000,
            198000.00
        ),
        (
            'HB-R956',
            '4900000000031',
            'HL ロードハンドルバー',
            'HL Road Handlebars',
            'HANDLEBARS',
            NULL,
            'R',
            'H',
            NULL,
            NULL,
            NULL,
            NULL,
            'STANDARD',
            18800,
            8200.00
        ),
        (
            'LJ-0192-M',
            '4900000000048',
            '長袖ロゴジャージ M',
            'Long-Sleeve Logo Jersey, M',
            'JERSEYS',
            NULL,
            'S',
            NULL,
            'U',
            'Multi',
            'M',
            NULL,
            'STANDARD',
            7800,
            3100.00
        ),
        (
            'HL-U509-R',
            '4900000000055',
            'スポーツ 100 ヘルメット レッド',
            'Sport-100 Helmet, Red',
            'HELMETS',
            NULL,
            'S',
            NULL,
            NULL,
            'Red',
            NULL,
            NULL,
            'STANDARD',
            5980,
            2300.00
        ),
        (
            'NG-GEL-24',
            '4900000000062',
            'エナジージェル 24個入',
            'Energy Gel 24-pack',
            'ENERGY_GELS',
            NULL,
            NULL,
            NULL,
            NULL,
            NULL,
            NULL,
            NULL,
            'REDUCED',
            4320,
            2100.00
        )
) AS v (number, jan, n, ne, sub, model, line, class, style, color, size, size_unit, tax, lp, cost)
INNER JOIN production.product_subcategory AS s ON v.sub = s.subcategory_code
LEFT JOIN production.product_model AS m ON v.model = m.product_model_code;

INSERT INTO production.product_cost_history (product_id, start_date, standard_cost)
SELECT
    product_id,
    sell_start_date,
    standard_cost
FROM production.product;
INSERT INTO production.product_list_price_history (product_id, start_date, list_price)
SELECT
    product_id,
    sell_start_date,
    list_price
FROM production.product;
INSERT INTO sales.special_offer_product (special_offer_id, product_id)
SELECT
    o.special_offer_id,
    p.product_id
FROM sales.special_offer AS o CROSS JOIN production.product AS p
WHERE o.special_offer_code = 'NO_DISCOUNT';

-- 仕切率: dealers 65%, mass retailers 60% of list price; FY2026 price revision on 2026-04-01.
INSERT INTO sales.price_list_item (price_list_id, product_id, start_date, end_date, unit_price)
SELECT
    pl.price_list_id,
    p.product_id,
    d.start_date,
    d.end_date,
    round(p.list_price * d.factor * CASE pl.price_list_code WHEN 'PL-JP-DEALER' THEN 0.65 ELSE 0.60 END) AS unit_price
FROM sales.price_list AS pl
CROSS JOIN production.product AS p
CROSS JOIN
    (VALUES (date '2024-04-01', date '2026-03-31', 0.95), (date '2026-04-01', NULL::date, 1.00))
        AS d (start_date, end_date, factor)
WHERE pl.price_list_code IN ('PL-JP-DEALER', 'PL-JP-MASS');

-- business entity -> store -> customer -> payer alias; then addresses (one row per purpose)
DO $$
DECLARE
    r      record;
    v_id   bigint;
    v_cust bigint;
BEGIN
    FOR r IN SELECT * FROM (VALUES
        ('C000001','株式会社サンプルサイクル東京','ｻﾝﾌﾟﾙｻｲｸﾙﾄｳｷﾖｳ','1000000000001','SPECIALTY_DEALER','JP-EAST','E0101','PL-JP-DEALER','EOM_NEXT_EOM',5000000,'EMAIL','ｶ)ｻﾝﾌﾟﾙｻｲｸﾙﾄｳｷﾖｳ'),
        ('C000002','株式会社ホームセンター例示','ﾎｰﾑｾﾝﾀｰﾚｲｼﾞ','1000000000002','MASS_RETAILER','JP-WEST','E0201','PL-JP-MASS','D20_NEXT_D10',30000000,'EDI','ｶ)ﾎｰﾑｾﾝﾀｰﾚｲｼﾞ'),
        ('C000003','有限会社小規模輪店','ｼｮｳｷﾎﾞﾘﾝﾃﾝ','1000000000003','SPECIALTY_DEALER','JP-WEST','E0201','PL-JP-DEALER','NET30',300000,'POST','ﾕ)ｼｮｳｷﾎﾞﾘﾝﾃﾝ')
    ) v(number, name, kana, corp, segment, territory, sales_person, price_list, term, credit_limit, delivery, payer) LOOP
        INSERT INTO person.business_entity DEFAULT VALUES RETURNING business_entity_id INTO v_id;
        INSERT INTO sales.store (business_entity_id, name, name_kana, corporate_number, customer_segment, sales_person_id)
        SELECT v_id, r.name, r.kana, r.corp, r.segment, business_entity_id
        FROM human_resources.employee WHERE employee_number = r.sales_person;
        INSERT INTO sales.customer (store_id, territory_id, account_number, price_list_id, payment_term_code, currency_code,
                                    credit_limit_jpy, invoice_delivery_method, onboarded_on)
        SELECT v_id, t.territory_id, r.number, pl.price_list_id, r.term, 'JPY', r.credit_limit, r.delivery, '2020-04-01'
        FROM sales.sales_territory t, sales.price_list pl
        WHERE t.territory_code = r.territory AND pl.price_list_code = r.price_list
        RETURNING customer_id INTO v_cust;
        INSERT INTO ar.customer_payer_alias (customer_id, payer_name) VALUES (v_cust, r.payer);
    END LOOP;
END $$;

INSERT INTO person.address (address_code, address_name, postal_code, state_province_id, city, address_line1)
SELECT
    v.code,
    v.n,
    v.zip,
    sp.state_province_id,
    v.city,
    v.line1
FROM (
    VALUES
        ('C000001-HQ', '本店', '100-0001', '13', '千代田区', '架空町1-1-1'),
        ('C000002-HQ', '本社経理部', '530-0001', '27', '大阪市北区', '架空町2-2-2'),
        ('C000002-DC-01', '西日本物流センター', '590-0001', '27', '堺市', '架空町3-3-3'),
        ('C000003-HQ', '本店', '650-0001', '28', '神戸市中央区', '架空町4-4-4')
) AS v (code, n, zip, pref, city, line1)
INNER JOIN person.state_province AS sp ON sp.country_region_code = 'JP' AND v.pref = sp.state_province_code;

INSERT INTO person.business_entity_address (business_entity_id, address_id, address_type_id)
SELECT
    c.store_id,
    a.address_id,
    t.address_type_id
FROM (
    VALUES
        ('C000001', 'C000001-HQ', 'Billing'), ('C000001', 'C000001-HQ', 'Shipping'),
        ('C000002', 'C000002-HQ', 'Billing'), ('C000002', 'C000002-DC-01', 'Shipping'),
        ('C000003', 'C000003-HQ', 'Billing'), ('C000003', 'C000003-HQ', 'Shipping')
) AS v (number, address, purpose)
INNER JOIN sales.customer AS c ON v.number = c.account_number
INNER JOIN person.address AS a ON v.address = a.address_code
INNER JOIN person.address_type AS t ON v.purpose = t.name;

INSERT INTO
    sales.currency_rate (currency_rate_date, from_currency_code, to_currency_code, average_rate, end_of_day_rate)
SELECT
    d::date,
    'USD' AS from_currency_code,
    'JPY' AS to_currency_code,
    150 + 5 * sin(extract(DOY FROM d) / 20.0) AS average_rate,
    150 + 5 * sin(extract(DOY FROM d) / 20.0) AS end_of_day_rate
FROM generate_series(date '2026-04-01', date '2027-03-31', interval '1 day') AS d;

COMMIT;
