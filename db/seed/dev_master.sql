-- =============================================================================
-- Minimal master data for local development and tests.
-- The full-volume master data (≈1,500 customers, ≈3,000 SKUs) is created by the
-- simulator through the API (API-first), not by SQL.
-- Product taxonomy follows AdventureWorks Production.ProductCategory /
-- ProductSubcategory, plus a NUTRITION category to exercise the reduced tax rate.
-- =============================================================================
BEGIN;
SET LOCAL app.principal = 'seed';

INSERT INTO mdm.sales_territory (territory_code, name, territory_group) VALUES
  ('JP',      '国内営業本部', '国内'),
  ('OVERSEAS','海外営業部',   '海外');
INSERT INTO mdm.sales_territory (territory_code, name, territory_group, parent_territory_id)
SELECT c, n, '国内', (SELECT sales_territory_id FROM mdm.sales_territory WHERE territory_code = 'JP')
FROM (VALUES ('JP-EAST','東日本営業部'), ('JP-CENTRAL','中部営業部'), ('JP-WEST','西日本営業部')) v(c, n);
INSERT INTO mdm.sales_territory (territory_code, name, territory_group, parent_territory_id)
SELECT 'APAC', 'アジア太平洋', '海外', sales_territory_id FROM mdm.sales_territory WHERE territory_code = 'OVERSEAS';

INSERT INTO mdm.employee (employee_code, family_name, given_name, email, department, job_title, hire_date) VALUES
  ('E0001', '山田', '太郎', 'e0001@awj.example', '営業本部', '営業本部長', '2005-04-01'),
  ('E0101', '佐藤', '花子', 'e0101@awj.example', '東日本営業部', '営業担当', '2015-04-01'),
  ('E0201', '鈴木', '一郎', 'e0201@awj.example', '西日本営業部', '営業担当', '2018-04-01');
UPDATE mdm.employee SET manager_employee_id = (SELECT employee_id FROM mdm.employee WHERE employee_code = 'E0001')
WHERE employee_code <> 'E0001';

INSERT INTO mdm.sales_territory_assignment (employee_id, sales_territory_id, valid_from, annual_quota_jpy)
SELECT e.employee_id, t.sales_territory_id, '2026-04-01', 1500000000
FROM (VALUES ('E0101','JP-EAST'), ('E0201','JP-WEST')) v(e, t)
JOIN mdm.employee e ON e.employee_code = v.e
JOIN mdm.sales_territory t ON t.territory_code = v.t;

INSERT INTO mdm.warehouse (warehouse_code, name, country_code, region_code) VALUES
  ('WH-KANTO', '関東物流センター (埼玉)', 'JP', '11'),
  ('WH-KANSAI','関西物流センター (大阪)', 'JP', '27');

INSERT INTO mdm.product_category (category_code, name, name_en) VALUES
  ('BIKES','完成車','Bikes'), ('COMPONENTS','パーツ','Components'),
  ('CLOTHING','ウェア','Clothing'), ('ACCESSORIES','アクセサリー','Accessories'),
  ('NUTRITION','補給食','Nutrition');

INSERT INTO mdm.product_subcategory (subcategory_code, product_category_id, name, name_en)
SELECT s, c.product_category_id, n, ne
FROM (VALUES ('ROAD_BIKES','BIKES','ロードバイク','Road Bikes'),
             ('MOUNTAIN_BIKES','BIKES','マウンテンバイク','Mountain Bikes'),
             ('HANDLEBARS','COMPONENTS','ハンドルバー','Handlebars'),
             ('JERSEYS','CLOTHING','ジャージ','Jerseys'),
             ('HELMETS','ACCESSORIES','ヘルメット','Helmets'),
             ('ENERGY_GELS','NUTRITION','エナジージェル','Energy Gels')) v(s, cat, n, ne)
JOIN mdm.product_category c ON c.category_code = v.cat;

INSERT INTO mdm.product (sku, jan_code, name, name_en, product_subcategory_id, product_line, color, size,
                         uom_code, tax_category_code, list_price_jpy, standard_cost_jpy, sell_start_date)
SELECT v.sku, v.jan, v.n, v.ne, s.product_subcategory_id, v.pl, v.color, v.size, 'EA', v.tax, v.lp, v.cost, '2024-04-01'
FROM (VALUES
  ('BK-R93R-56','4900000000017','ロード 150 レッド 56','Road-150 Red, 56','ROAD_BIKES','ROAD','Red','56','STANDARD',398000,215000.00),
  ('BK-M82B-44','4900000000024','マウンテン 100 ブラック 44','Mountain-100 Black, 44','MOUNTAIN_BIKES','MOUNTAIN','Black','44','STANDARD',368000,198000.00),
  ('HB-R956',   '4900000000031','HL ロードハンドルバー','HL Road Handlebars','HANDLEBARS','ROAD',NULL,NULL,'STANDARD',18800,8200.00),
  ('LJ-0192-M', '4900000000048','長袖ロゴジャージ M','Long-Sleeve Logo Jersey, M','JERSEYS','STANDARD','Multi','M','STANDARD',7800,3100.00),
  ('HL-U509-R', '4900000000055','スポーツ 100 ヘルメット レッド','Sport-100 Helmet, Red','HELMETS','STANDARD','Red',NULL,'STANDARD',5980,2300.00),
  ('NG-GEL-24', '4900000000062','エナジージェル 24個入','Energy Gel 24-pack','ENERGY_GELS',NULL,NULL,NULL,'REDUCED',4320,2100.00)
) v(sku, jan, n, ne, sub, pl, color, size, tax, lp, cost)
JOIN mdm.product_subcategory s ON s.subcategory_code = v.sub;

INSERT INTO mdm.product_cost_history (product_id, valid_from, standard_cost_jpy)
SELECT product_id, '2024-04-01', standard_cost_jpy FROM mdm.product;

INSERT INTO mdm.price_list (price_list_code, name, currency_code) VALUES
  ('PL-JP-DEALER', '国内専門店向け', 'JPY'),
  ('PL-JP-MASS',   '国内量販店向け', 'JPY'),
  ('PL-US-DIST',   '海外代理店向け (USD)', 'USD');

-- 仕切率: dealers 65%, mass retailers 60% of list price; FY2026 price revision on 2026-04-01.
INSERT INTO mdm.price_list_item (price_list_id, product_id, valid_from, valid_to, unit_price)
SELECT pl.price_list_id, p.product_id, d.valid_from, d.valid_to,
       round(p.list_price_jpy * d.factor * CASE pl.price_list_code WHEN 'PL-JP-DEALER' THEN 0.65 ELSE 0.60 END)
FROM mdm.price_list pl
CROSS JOIN mdm.product p
CROSS JOIN (VALUES (date '2024-04-01', date '2026-04-01', 0.95), (date '2026-04-01', NULL::date, 1.00)) d(valid_from, valid_to, factor)
WHERE pl.price_list_code IN ('PL-JP-DEALER', 'PL-JP-MASS');

INSERT INTO mdm.customer (customer_code, name, name_kana, corporate_number, customer_segment, sales_territory_id,
                          account_manager_id, price_list_id, payment_term_code, currency_code, credit_limit_jpy,
                          invoice_delivery_method, onboarded_on)
SELECT v.code, v.n, v.kana, v.corp, v.seg, t.sales_territory_id, e.employee_id, pl.price_list_id, v.term, v.cur, v.limit_, v.deliv, '2020-04-01'
FROM (VALUES
  ('C000001','株式会社サンプルサイクル東京','ｻﾝﾌﾟﾙｻｲｸﾙﾄｳｷﾖｳ','1000000000001','SPECIALTY_DEALER','JP-EAST','E0101','PL-JP-DEALER','EOM_NEXT_EOM','JPY',5000000,'EMAIL'),
  ('C000002','株式会社ホームセンター例示','ﾎｰﾑｾﾝﾀｰﾚｲｼﾞ','1000000000002','MASS_RETAILER','JP-WEST','E0201','PL-JP-MASS','D20_NEXT_D10','JPY',30000000,'EDI'),
  ('C000003','有限会社小規模輪店','ｼｮｳｷﾎﾞﾘﾝﾃﾝ','1000000000003','SPECIALTY_DEALER','JP-WEST','E0201','PL-JP-DEALER','NET30','JPY',300000,'POST')
) v(code, n, kana, corp, seg, terr, emp, pl, term, cur, limit_, deliv)
JOIN mdm.sales_territory t ON t.territory_code = v.terr
JOIN mdm.employee e ON e.employee_code = v.emp
JOIN mdm.price_list pl ON pl.price_list_code = v.pl;

INSERT INTO mdm.customer_site (customer_id, site_code, site_usage, name, postal_code, country_code, region_code, city, address_line1)
SELECT c.customer_id, v.site, v.usage, v.n, v.zip, 'JP', v.pref, v.city, v.addr
FROM (VALUES
  ('C000001','HQ','BOTH','本店','100-0001','13','千代田区','架空町1-1-1'),
  ('C000002','HQ','BILL_TO','本社経理部','530-0001','27','大阪市北区','架空町2-2-2'),
  ('C000002','DC-01','SHIP_TO','西日本物流センター','590-0001','27','堺市','架空町3-3-3'),
  ('C000003','HQ','BOTH','本店','650-0001','28','神戸市中央区','架空町4-4-4')
) v(cust, site, usage, n, zip, pref, city, addr)
JOIN mdm.customer c ON c.customer_code = v.cust;

INSERT INTO mdm.customer_payer_alias (customer_id, payer_name)
SELECT c.customer_id, v.payer
FROM (VALUES ('C000001','ｶ)ｻﾝﾌﾟﾙｻｲｸﾙﾄｳｷﾖｳ'), ('C000002','ｶ)ﾎｰﾑｾﾝﾀｰﾚｲｼﾞ'), ('C000003','ﾕ)ｼｮｳｷﾎﾞﾘﾝﾃﾝ')) v(cust, payer)
JOIN mdm.customer c ON c.customer_code = v.cust;

INSERT INTO ref.exchange_rate (currency_code, rate_date, rate_to_jpy)
SELECT 'USD', d::date, 150 + 5 * sin(extract(doy FROM d) / 20.0)
FROM generate_series(date '2026-04-01', date '2027-03-31', interval '1 day') d;

COMMIT;
