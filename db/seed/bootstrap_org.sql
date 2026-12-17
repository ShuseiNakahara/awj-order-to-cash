-- =============================================================================
-- Organisation bootstrap: data that in a real company comes from HR / the
-- product management department rather than from O2C users. Loaded once by
-- SQL after migrations. Customers, products, prices and exchange rates are
-- created by the simulator through the API (API-first).
-- Product taxonomy = AdventureWorks Production.ProductCategory /
-- ProductSubcategory (all 37 subcategories) + NUTRITION (reduced tax rate).
-- =============================================================================
BEGIN;
SET LOCAL app.principal = 'bootstrap';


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
  ('E0102', '高橋', '健', 'e0102@awj.example', '東日本営業部', '営業担当', '2017-04-01'),
  ('E0103', '田中', '美咲', 'e0103@awj.example', '東日本営業部', '営業担当', '2020-04-01'),
  ('E0151', '伊藤', '誠', 'e0151@awj.example', '中部営業部', '営業担当', '2016-04-01'),
  ('E0152', '渡辺', '彩', 'e0152@awj.example', '中部営業部', '営業担当', '2021-04-01'),
  ('E0201', '鈴木', '一郎', 'e0201@awj.example', '西日本営業部', '営業担当', '2018-04-01'),
  ('E0202', '中村', '翔', 'e0202@awj.example', '西日本営業部', '営業担当', '2019-04-01'),
  ('E0203', '小林', '優子', 'e0203@awj.example', '西日本営業部', '営業担当', '2022-04-01'),
  ('E0301', '加藤', 'ケン', 'e0301@awj.example', '海外営業部', '営業担当', '2014-04-01');
UPDATE mdm.employee SET manager_employee_id = (SELECT employee_id FROM mdm.employee WHERE employee_code = 'E0001')
WHERE employee_code <> 'E0001';

INSERT INTO mdm.sales_territory_assignment (employee_id, sales_territory_id, valid_from, annual_quota_jpy)
SELECT e.employee_id, t.sales_territory_id, '2026-04-01', 1500000000
FROM (VALUES ('E0101','JP-EAST'),('E0102','JP-EAST'),('E0103','JP-EAST'),('E0151','JP-CENTRAL'),('E0152','JP-CENTRAL'),
             ('E0201','JP-WEST'),('E0202','JP-WEST'),('E0203','JP-WEST'),('E0301','APAC')) v(e, t)
JOIN mdm.employee e ON e.employee_code = v.e
JOIN mdm.sales_territory t ON t.territory_code = v.t;

INSERT INTO mdm.warehouse (warehouse_code, name, country_code, region_code) VALUES
  ('WH-KANTO', '関東物流センター (埼玉)', 'JP', '11'),
  ('WH-KANSAI','関西物流センター (大阪)', 'JP', '27');

INSERT INTO mdm.price_list (price_list_code, name, currency_code) VALUES
  ('PL-JP-DEALER', '国内専門店向け', 'JPY'),
  ('PL-JP-MASS',   '国内量販店向け', 'JPY'),
  ('PL-JP-EC',     '国内EC事業者向け', 'JPY'),
  ('PL-JP-CORP',   '国内法人直販向け', 'JPY'),
  ('PL-US-DIST',   '海外代理店向け (USD)', 'USD');

INSERT INTO mdm.product_category (category_code, name, name_en) VALUES
  ('BIKES','完成車','Bikes'), ('COMPONENTS','パーツ','Components'),
  ('CLOTHING','ウェア','Clothing'), ('ACCESSORIES','アクセサリー','Accessories'),
  ('NUTRITION','補給食','Nutrition');

INSERT INTO mdm.product_subcategory (subcategory_code, product_category_id, name, name_en)
SELECT s, c.product_category_id, n, ne
FROM (VALUES ('MOUNTAIN_BIKES','BIKES','マウンテンバイク','Mountain Bikes'),
             ('ROAD_BIKES','BIKES','ロードバイク','Road Bikes'),
             ('TOURING_BIKES','BIKES','ツーリングバイク','Touring Bikes'),
             ('HANDLEBARS','COMPONENTS','ハンドルバー','Handlebars'),
             ('BOTTOM_BRACKETS','COMPONENTS','ボトムブラケット','Bottom Brackets'),
             ('BRAKES','COMPONENTS','ブレーキ','Brakes'),
             ('CHAINS','COMPONENTS','チェーン','Chains'),
             ('CRANKSETS','COMPONENTS','クランクセット','Cranksets'),
             ('DERAILLEURS','COMPONENTS','ディレイラー','Derailleurs'),
             ('FORKS','COMPONENTS','フォーク','Forks'),
             ('HEADSETS','COMPONENTS','ヘッドセット','Headsets'),
             ('MOUNTAIN_FRAMES','COMPONENTS','MTBフレーム','Mountain Frames'),
             ('PEDALS','COMPONENTS','ペダル','Pedals'),
             ('ROAD_FRAMES','COMPONENTS','ロードフレーム','Road Frames'),
             ('SADDLES','COMPONENTS','サドル','Saddles'),
             ('TOURING_FRAMES','COMPONENTS','ツーリングフレーム','Touring Frames'),
             ('WHEELS','COMPONENTS','ホイール','Wheels'),
             ('BIB_SHORTS','CLOTHING','ビブショーツ','Bib-Shorts'),
             ('CAPS','CLOTHING','キャップ','Caps'),
             ('GLOVES','CLOTHING','グローブ','Gloves'),
             ('JERSEYS','CLOTHING','ジャージ','Jerseys'),
             ('SHORTS','CLOTHING','ショーツ','Shorts'),
             ('SOCKS','CLOTHING','ソックス','Socks'),
             ('TIGHTS','CLOTHING','タイツ','Tights'),
             ('VESTS','CLOTHING','ベスト','Vests'),
             ('BIKE_RACKS','ACCESSORIES','サイクルラック','Bike Racks'),
             ('BIKE_STANDS','ACCESSORIES','スタンド','Bike Stands'),
             ('BOTTLES_AND_CAGES','ACCESSORIES','ボトル・ケージ','Bottles and Cages'),
             ('CLEANERS','ACCESSORIES','クリーナー','Cleaners'),
             ('FENDERS','ACCESSORIES','フェンダー','Fenders'),
             ('HELMETS','ACCESSORIES','ヘルメット','Helmets'),
             ('HYDRATION_PACKS','ACCESSORIES','ハイドレーションパック','Hydration Packs'),
             ('LIGHTS','ACCESSORIES','ライト','Lights'),
             ('LOCKS','ACCESSORIES','ロック','Locks'),
             ('PANNIERS','ACCESSORIES','パニアバッグ','Panniers'),
             ('PUMPS','ACCESSORIES','ポンプ','Pumps'),
             ('TIRES_AND_TUBES','ACCESSORIES','タイヤ・チューブ','Tires and Tubes'),
             ('ENERGY_GELS','NUTRITION','エナジージェル','Energy Gels'),
             ('ENERGY_BARS','NUTRITION','エナジーバー','Energy Bars'),
             ('SPORTS_DRINKS','NUTRITION','スポーツドリンク粉末','Sports Drink Mix')) v(s, cat, n, ne)
JOIN mdm.product_category c ON c.category_code = v.cat;

COMMIT;
