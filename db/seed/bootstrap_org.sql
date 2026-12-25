-- =============================================================================
-- Organisation bootstrap: data that in a real company comes from HR / the
-- product management department rather than from O2C users. Loaded once by
-- SQL after migrations. Customers, products, prices, special offers and
-- currency rates are created by the simulator through the API (API-first).
-- Product taxonomy = AdventureWorks Production.ProductCategory /
-- ProductSubcategory (all 37 subcategories) + NUTRITION (reduced tax rate).
-- =============================================================================
BEGIN;
SELECT set_config('app.principal', 'bootstrap', TRUE);

INSERT INTO sales.sales_territory (territory_code, name, country_region_code, group_name) VALUES
    ('JP-EAST', '東日本', 'JP', '国内'),
    ('JP-CENTRAL', '中部', 'JP', '国内'),
    ('JP-WEST', '西日本', 'JP', '国内'),
    ('APAC', 'アジア太平洋', NULL, '海外');

INSERT INTO person.state_province (country_region_code, state_province_code, name, name_en, area_name, territory_id)
SELECT
    v.cc,
    v.code,
    v.n,
    v.ne,
    v.area,
    t.territory_id
FROM (
    VALUES
        ('JP', '01', '北海道', 'Hokkaido', '北海道', 'JP-EAST'),
        ('JP', '02', '青森県', 'Aomori', '東北', 'JP-EAST'),
        ('JP', '03', '岩手県', 'Iwate', '東北', 'JP-EAST'),
        ('JP', '04', '宮城県', 'Miyagi', '東北', 'JP-EAST'),
        ('JP', '05', '秋田県', 'Akita', '東北', 'JP-EAST'),
        ('JP', '06', '山形県', 'Yamagata', '東北', 'JP-EAST'),
        ('JP', '07', '福島県', 'Fukushima', '東北', 'JP-EAST'),
        ('JP', '08', '茨城県', 'Ibaraki', '関東', 'JP-EAST'),
        ('JP', '09', '栃木県', 'Tochigi', '関東', 'JP-EAST'),
        ('JP', '10', '群馬県', 'Gunma', '関東', 'JP-EAST'),
        ('JP', '11', '埼玉県', 'Saitama', '関東', 'JP-EAST'),
        ('JP', '12', '千葉県', 'Chiba', '関東', 'JP-EAST'),
        ('JP', '13', '東京都', 'Tokyo', '関東', 'JP-EAST'),
        ('JP', '14', '神奈川県', 'Kanagawa', '関東', 'JP-EAST'),
        ('JP', '15', '新潟県', 'Niigata', '中部', 'JP-CENTRAL'),
        ('JP', '16', '富山県', 'Toyama', '中部', 'JP-CENTRAL'),
        ('JP', '17', '石川県', 'Ishikawa', '中部', 'JP-CENTRAL'),
        ('JP', '18', '福井県', 'Fukui', '中部', 'JP-CENTRAL'),
        ('JP', '19', '山梨県', 'Yamanashi', '中部', 'JP-CENTRAL'),
        ('JP', '20', '長野県', 'Nagano', '中部', 'JP-CENTRAL'),
        ('JP', '21', '岐阜県', 'Gifu', '中部', 'JP-CENTRAL'),
        ('JP', '22', '静岡県', 'Shizuoka', '中部', 'JP-CENTRAL'),
        ('JP', '23', '愛知県', 'Aichi', '中部', 'JP-CENTRAL'),
        ('JP', '24', '三重県', 'Mie', '近畿', 'JP-CENTRAL'),
        ('JP', '25', '滋賀県', 'Shiga', '近畿', 'JP-WEST'),
        ('JP', '26', '京都府', 'Kyoto', '近畿', 'JP-WEST'),
        ('JP', '27', '大阪府', 'Osaka', '近畿', 'JP-WEST'),
        ('JP', '28', '兵庫県', 'Hyogo', '近畿', 'JP-WEST'),
        ('JP', '29', '奈良県', 'Nara', '近畿', 'JP-WEST'),
        ('JP', '30', '和歌山県', 'Wakayama', '近畿', 'JP-WEST'),
        ('JP', '31', '鳥取県', 'Tottori', '中国', 'JP-WEST'),
        ('JP', '32', '島根県', 'Shimane', '中国', 'JP-WEST'),
        ('JP', '33', '岡山県', 'Okayama', '中国', 'JP-WEST'),
        ('JP', '34', '広島県', 'Hiroshima', '中国', 'JP-WEST'),
        ('JP', '35', '山口県', 'Yamaguchi', '中国', 'JP-WEST'),
        ('JP', '36', '徳島県', 'Tokushima', '四国', 'JP-WEST'),
        ('JP', '37', '香川県', 'Kagawa', '四国', 'JP-WEST'),
        ('JP', '38', '愛媛県', 'Ehime', '四国', 'JP-WEST'),
        ('JP', '39', '高知県', 'Kochi', '四国', 'JP-WEST'),
        ('JP', '40', '福岡県', 'Fukuoka', '九州・沖縄', 'JP-WEST'),
        ('JP', '41', '佐賀県', 'Saga', '九州・沖縄', 'JP-WEST'),
        ('JP', '42', '長崎県', 'Nagasaki', '九州・沖縄', 'JP-WEST'),
        ('JP', '43', '熊本県', 'Kumamoto', '九州・沖縄', 'JP-WEST'),
        ('JP', '44', '大分県', 'Oita', '九州・沖縄', 'JP-WEST'),
        ('JP', '45', '宮崎県', 'Miyazaki', '九州・沖縄', 'JP-WEST'),
        ('JP', '46', '鹿児島県', 'Kagoshima', '九州・沖縄', 'JP-WEST'),
        ('JP', '47', '沖縄県', 'Okinawa', '九州・沖縄', 'JP-WEST'),
        ('US', 'CA', 'カリフォルニア州', 'California', NULL, 'APAC'),
        ('US', 'WA', 'ワシントン州', 'Washington', NULL, 'APAC'),
        ('TW', 'TPE', '台北市', 'Taipei', NULL, 'APAC'),
        ('AU', 'NSW', 'ニューサウスウェールズ州', 'New South Wales', NULL, 'APAC')
) AS v (cc, code, n, ne, area, terr)
INNER JOIN sales.sales_territory AS t ON v.terr = t.territory_code;

INSERT INTO human_resources.department (name, group_name) VALUES
    ('営業本部', '営業'), ('東日本営業部', '営業'), ('中部営業部', '営業'), ('西日本営業部', '営業'), ('海外営業部', '営業');

-- business entity -> person -> email address -> employee -> department -> sales person
DO $$
DECLARE
    r    record;
    v_id bigint;
BEGIN
    FOR r IN SELECT * FROM (VALUES
        ('E0001', '山田', '太郎', '営業本部',     '営業本部長', date '2005-04-01', NULL),
        ('E0101', '佐藤', '花子', '東日本営業部', '営業担当',   '2015-04-01', 'JP-EAST'),
        ('E0102', '高橋', '健',   '東日本営業部', '営業担当',   '2017-04-01', 'JP-EAST'),
        ('E0103', '田中', '美咲', '東日本営業部', '営業担当',   '2020-04-01', 'JP-EAST'),
        ('E0151', '伊藤', '誠',   '中部営業部',   '営業担当',   '2016-04-01', 'JP-CENTRAL'),
        ('E0152', '渡辺', '彩',   '中部営業部',   '営業担当',   '2021-04-01', 'JP-CENTRAL'),
        ('E0201', '鈴木', '一郎', '西日本営業部', '営業担当',   '2018-04-01', 'JP-WEST'),
        ('E0202', '中村', '翔',   '西日本営業部', '営業担当',   '2019-04-01', 'JP-WEST'),
        ('E0203', '小林', '優子', '西日本営業部', '営業担当',   '2022-04-01', 'JP-WEST'),
        ('E0301', '加藤', 'ケン', '海外営業部',   '営業担当',   '2014-04-01', 'APAC')
    ) v(number, last_name, first_name, department, job_title, hire_date, territory) LOOP
        INSERT INTO person.business_entity DEFAULT VALUES RETURNING business_entity_id INTO v_id;
        INSERT INTO person.person (business_entity_id, person_type, last_name, first_name)
        VALUES (v_id, CASE WHEN r.territory IS NULL THEN 'EM' ELSE 'SP' END, r.last_name, r.first_name);
        INSERT INTO person.email_address (business_entity_id, email_address)
        VALUES (v_id, lower(r.number) || '@awj.example');
        INSERT INTO human_resources.employee (business_entity_id, employee_number, manager_id, job_title, hire_date)
        VALUES (v_id, r.number, (SELECT business_entity_id FROM human_resources.employee WHERE employee_number = 'E0001'),
                r.job_title, r.hire_date);
        INSERT INTO human_resources.employee_department_history (business_entity_id, department_id, start_date)
        SELECT v_id, department_id, r.hire_date FROM human_resources.department WHERE name = r.department;
        IF r.territory IS NOT NULL THEN
            INSERT INTO sales.sales_person (business_entity_id, territory_id, sales_quota)
            SELECT v_id, territory_id, 1500000000 FROM sales.sales_territory WHERE territory_code = r.territory;
            INSERT INTO sales.sales_territory_history (business_entity_id, territory_id, start_date)
            SELECT v_id, territory_id, '2026-04-01' FROM sales.sales_person WHERE business_entity_id = v_id;
            INSERT INTO sales.sales_person_quota_history (business_entity_id, quota_date, sales_quota)
            VALUES (v_id, '2026-04-01', 1500000000);
        END IF;
    END LOOP;
END $$;

INSERT INTO production.location (location_code, name, state_province_id)
SELECT
    v.code,
    v.n,
    sp.state_province_id
FROM (VALUES ('WH-KANTO', '関東物流センター (埼玉)', '11'), ('WH-KANSAI', '関西物流センター (大阪)', '27')) AS v (code, n, pref)
INNER JOIN person.state_province AS sp ON sp.country_region_code = 'JP' AND v.pref = sp.state_province_code;

INSERT INTO sales.price_list (price_list_code, name, currency_code) VALUES
    ('PL-JP-DEALER', '国内専門店向け', 'JPY'),
    ('PL-JP-MASS', '国内量販店向け', 'JPY'),
    ('PL-JP-EC', '国内EC事業者向け', 'JPY'),
    ('PL-JP-CORP', '国内法人直販向け', 'JPY'),
    ('PL-US-DIST', '海外代理店向け (USD)', 'USD');

INSERT INTO production.product_category (category_code, name, name_en) VALUES
    ('BIKES', '完成車', 'Bikes'), ('COMPONENTS', 'パーツ', 'Components'),
    ('CLOTHING', 'ウェア', 'Clothing'), ('ACCESSORIES', 'アクセサリー', 'Accessories'),
    ('NUTRITION', '補給食', 'Nutrition');

INSERT INTO production.product_subcategory (subcategory_code, product_category_id, name, name_en)
SELECT
    v.s,
    c.product_category_id,
    v.n,
    v.ne
FROM (
    VALUES
        ('MOUNTAIN_BIKES', 'BIKES', 'マウンテンバイク', 'Mountain Bikes'),
        ('ROAD_BIKES', 'BIKES', 'ロードバイク', 'Road Bikes'),
        ('TOURING_BIKES', 'BIKES', 'ツーリングバイク', 'Touring Bikes'),
        ('HANDLEBARS', 'COMPONENTS', 'ハンドルバー', 'Handlebars'),
        ('BOTTOM_BRACKETS', 'COMPONENTS', 'ボトムブラケット', 'Bottom Brackets'),
        ('BRAKES', 'COMPONENTS', 'ブレーキ', 'Brakes'),
        ('CHAINS', 'COMPONENTS', 'チェーン', 'Chains'),
        ('CRANKSETS', 'COMPONENTS', 'クランクセット', 'Cranksets'),
        ('DERAILLEURS', 'COMPONENTS', 'ディレイラー', 'Derailleurs'),
        ('FORKS', 'COMPONENTS', 'フォーク', 'Forks'),
        ('HEADSETS', 'COMPONENTS', 'ヘッドセット', 'Headsets'),
        ('MOUNTAIN_FRAMES', 'COMPONENTS', 'MTBフレーム', 'Mountain Frames'),
        ('PEDALS', 'COMPONENTS', 'ペダル', 'Pedals'),
        ('ROAD_FRAMES', 'COMPONENTS', 'ロードフレーム', 'Road Frames'),
        ('SADDLES', 'COMPONENTS', 'サドル', 'Saddles'),
        ('TOURING_FRAMES', 'COMPONENTS', 'ツーリングフレーム', 'Touring Frames'),
        ('WHEELS', 'COMPONENTS', 'ホイール', 'Wheels'),
        ('BIB_SHORTS', 'CLOTHING', 'ビブショーツ', 'Bib-Shorts'),
        ('CAPS', 'CLOTHING', 'キャップ', 'Caps'),
        ('GLOVES', 'CLOTHING', 'グローブ', 'Gloves'),
        ('JERSEYS', 'CLOTHING', 'ジャージ', 'Jerseys'),
        ('SHORTS', 'CLOTHING', 'ショーツ', 'Shorts'),
        ('SOCKS', 'CLOTHING', 'ソックス', 'Socks'),
        ('TIGHTS', 'CLOTHING', 'タイツ', 'Tights'),
        ('VESTS', 'CLOTHING', 'ベスト', 'Vests'),
        ('BIKE_RACKS', 'ACCESSORIES', 'サイクルラック', 'Bike Racks'),
        ('BIKE_STANDS', 'ACCESSORIES', 'スタンド', 'Bike Stands'),
        ('BOTTLES_AND_CAGES', 'ACCESSORIES', 'ボトル・ケージ', 'Bottles and Cages'),
        ('CLEANERS', 'ACCESSORIES', 'クリーナー', 'Cleaners'),
        ('FENDERS', 'ACCESSORIES', 'フェンダー', 'Fenders'),
        ('HELMETS', 'ACCESSORIES', 'ヘルメット', 'Helmets'),
        ('HYDRATION_PACKS', 'ACCESSORIES', 'ハイドレーションパック', 'Hydration Packs'),
        ('LIGHTS', 'ACCESSORIES', 'ライト', 'Lights'),
        ('LOCKS', 'ACCESSORIES', 'ロック', 'Locks'),
        ('PANNIERS', 'ACCESSORIES', 'パニアバッグ', 'Panniers'),
        ('PUMPS', 'ACCESSORIES', 'ポンプ', 'Pumps'),
        ('TIRES_AND_TUBES', 'ACCESSORIES', 'タイヤ・チューブ', 'Tires and Tubes'),
        ('ENERGY_GELS', 'NUTRITION', 'エナジージェル', 'Energy Gels'),
        ('ENERGY_BARS', 'NUTRITION', 'エナジーバー', 'Energy Bars'),
        ('SPORTS_DRINKS', 'NUTRITION', 'スポーツドリンク粉末', 'Sports Drink Mix')
) AS v (s, cat, n, ne)
INNER JOIN production.product_category AS c ON v.cat = c.category_code;

COMMIT;
