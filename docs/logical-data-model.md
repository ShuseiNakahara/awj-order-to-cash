# 論理データモデル

全 57 テーブルと、外部キー 97 本による関係を、ER 図で示します。業務の対象と関係だけを確認する場合は、[概念データモデル](domain-model.md#概念データモデル)を参照してください。各テーブルの 1 行の単位、業務キー、AdventureWorks との差分は、[データベース設計](database-design.md)に記載しています。

概念データモデルの対象は、次の方針でテーブルに分割しています。

- 伝票を、ヘッダ (`_header`) と明細 (`_detail`) に分ける
- 請求書と赤伝を、`invoice_header` の 1 テーブルにまとめる
- 得意先を、企業 (`store`) と取引口座 (`customer`) に分ける ([理由](database-design.md#人と店舗の表現-businessentity))
- 多対多の関係を、間に置くテーブル (`special_offer_product`、`business_entity_address`) で表す

## 図の読み方

全テーブルを 1 枚に描くと線が重なるため、図を業務の領域ごとに分けています。各テーブルのキーと、そのテーブルが持つ外部キーは、領域別の図のいずれか 1 枚に記載しています。

| 表記         | 意味                                                                                 |
| ------------ | ------------------------------------------------------------------------------------ |
| 列が並ぶ箱   | その領域のテーブル。列は、主キー (PK)、外部キー (FK)、単独で一意な列 (UK) だけを示す |
| 名前だけの箱 | 他の領域のテーブル。列は、そのテーブルが属する領域の図に示す                         |
| 線上の列名   | 参照元のテーブルが持つ外部キーの列                                                   |

線の端の記号は[概念データモデル](domain-model.md#概念データモデル)と同じです。参照元の側が三又になり、参照先の側が「丸と縦線」の外部キーは NULL を許容します。参照元の側に三又がない線は、1 対 1 の関係です。

「1 件以上」の明細と状態履歴の件数は、API とトリガーが担保しています。外部キーでは、明細のない伝票を防止できません。

## 伝票の全体像

受注から消込までの伝票だけを抜き出した図です。

```mermaid
erDiagram
  sales_order_header["受注 sales.sales_order_header"]
  sales_order_detail["受注明細 sales.sales_order_detail"]
  shipment_header["出荷 fulfillment.shipment_header"]
  shipment_detail["出荷明細 fulfillment.shipment_detail"]
  sales_return_header["返品 fulfillment.sales_return_header"]
  sales_return_detail["返品明細 fulfillment.sales_return_detail"]
  invoice_header["請求書・赤伝 billing.invoice_header"]
  invoice_detail["請求明細 billing.invoice_detail"]
  receipt["入金 ar.receipt"]
  receipt_application["消込 ar.receipt_application"]
  invoice_header |o--o{ receipt_application : "invoice_id"
  receipt ||--o{ receipt_application : "receipt_id"
  invoice_header ||--|{ invoice_detail : "invoice_id"
  sales_return_detail |o--o{ invoice_detail : "sales_return_detail_id"
  shipment_detail |o--o{ invoice_detail : "shipment_detail_id"
  sales_return_header |o--o{ invoice_header : "sales_return_id"
  sales_return_header ||--|{ sales_return_detail : "sales_return_id"
  shipment_detail ||--o{ sales_return_detail : "shipment_detail_id"
  shipment_header ||--o{ sales_return_header : "shipment_id"
  sales_order_detail ||--o{ shipment_detail : "sales_order_detail_id"
  shipment_header ||--|{ shipment_detail : "shipment_id"
  sales_order_header ||--o{ shipment_header : "sales_order_id"
  sales_order_header ||--|{ sales_order_detail : "sales_order_id"
```

## 人、住所、連絡先

店舗と人は、`business_entity` の ID を共有します。仕組みは、データベース設計の「[人と店舗の表現](database-design.md#人と店舗の表現-businessentity)」で具体例とともに説明しています。

```mermaid
erDiagram
  business_entity["ビジネスエンティティ person.business_entity"] {
    bigint business_entity_id PK
  }
  person["人 person.person"] {
    bigint business_entity_id PK, FK
  }
  email_address["メールアドレス person.email_address"] {
    bigint business_entity_id PK, FK
    bigint email_address_id PK
  }
  person_phone["電話番号 person.person_phone"] {
    bigint business_entity_id PK, FK
    text phone_number PK
    bigint phone_number_type_id PK, FK
  }
  phone_number_type["電話番号の種類 person.phone_number_type"] {
    bigint phone_number_type_id PK
    text name UK
  }
  business_entity_contact["店舗の担当者 person.business_entity_contact"] {
    bigint business_entity_id PK, FK
    bigint person_id PK, FK
    bigint contact_type_id PK, FK
  }
  contact_type["担当者の役割 person.contact_type"] {
    bigint contact_type_id PK
    text name UK
  }
  address["住所 person.address"] {
    bigint address_id PK
    text address_code UK
    bigint state_province_id FK
  }
  address_type["住所の用途 person.address_type"] {
    bigint address_type_id PK
    text name UK
  }
  business_entity_address["店舗の住所 person.business_entity_address"] {
    bigint business_entity_id PK, FK
    bigint address_id PK, FK
    bigint address_type_id PK, FK
  }
  country_region["国 person.country_region"] {
    char country_region_code PK
    text name UK
  }
  state_province["都道府県・州 person.state_province"] {
    bigint state_province_id PK
    char country_region_code FK
    bigint territory_id FK
  }
  sales_territory["テリトリー sales.sales_territory"]
  state_province ||--o{ address : "state_province_id"
  address ||--o{ business_entity_address : "address_id"
  address_type ||--o{ business_entity_address : "address_type_id"
  business_entity ||--o{ business_entity_address : "business_entity_id"
  business_entity ||--o{ business_entity_contact : "business_entity_id"
  contact_type ||--o{ business_entity_contact : "contact_type_id"
  person ||--o{ business_entity_contact : "person_id"
  person ||--o{ email_address : "business_entity_id"
  business_entity ||--o| person : "business_entity_id"
  person ||--o{ person_phone : "business_entity_id"
  phone_number_type ||--o{ person_phone : "phone_number_type_id"
  country_region ||--o{ state_province : "country_region_code"
  sales_territory ||--o{ state_province : "territory_id"
```

## 社員と営業組織

```mermaid
erDiagram
  employee["社員 human_resources.employee"] {
    bigint business_entity_id PK, FK
    text employee_number UK
    text login_id UK
    bigint manager_id FK
  }
  department["部署 human_resources.department"] {
    bigint department_id PK
    text name UK
  }
  employee_department_history["所属部署の履歴 human_resources.employee_department_history"] {
    bigint business_entity_id PK, FK
    bigint department_id PK, FK
    date start_date PK
  }
  sales_person["営業担当者 sales.sales_person"] {
    bigint business_entity_id PK, FK
    bigint territory_id FK
  }
  sales_person_quota_history["売上目標の履歴 sales.sales_person_quota_history"] {
    bigint business_entity_id PK, FK
    date quota_date PK
  }
  sales_territory["テリトリー sales.sales_territory"] {
    bigint territory_id PK
    text territory_code UK
    text name UK
    char country_region_code FK
  }
  sales_territory_history["担当テリトリーの履歴 sales.sales_territory_history"] {
    bigint business_entity_id PK, FK
    bigint territory_id PK, FK
    date start_date PK
  }
  person["人 person.person"]
  country_region["国 person.country_region"]
  person ||--o| employee : "business_entity_id"
  employee |o--o{ employee : "manager_id"
  employee ||--o{ employee_department_history : "business_entity_id"
  department ||--o{ employee_department_history : "department_id"
  employee ||--o| sales_person : "business_entity_id"
  sales_territory |o--o{ sales_person : "territory_id"
  sales_person ||--o{ sales_person_quota_history : "business_entity_id"
  country_region |o--o{ sales_territory : "country_region_code"
  sales_person ||--o{ sales_territory_history : "business_entity_id"
  sales_territory ||--o{ sales_territory_history : "territory_id"
```

`employee.manager_id` は、上司にあたる社員を参照します。

## 商品

```mermaid
erDiagram
  product["商品 production.product"] {
    bigint product_id PK
    text product_number UK
    char jan_code UK
    text size_unit_measure_code FK
    text weight_unit_measure_code FK
    text unit_measure_code FK
    text tax_category_code FK
    bigint product_subcategory_id FK
    bigint product_model_id FK
  }
  product_model["商品モデル production.product_model"] {
    bigint product_model_id PK
    text product_model_code UK
  }
  product_subcategory["商品サブカテゴリ production.product_subcategory"] {
    bigint product_subcategory_id PK
    bigint product_category_id FK
    text subcategory_code UK
    text name UK
  }
  product_category["商品カテゴリ production.product_category"] {
    bigint product_category_id PK
    text category_code UK
    text name UK
  }
  product_cost_history["原価の履歴 production.product_cost_history"] {
    bigint product_id PK, FK
    date start_date PK
  }
  product_list_price_history["定価の履歴 production.product_list_price_history"] {
    bigint product_id PK, FK
    date start_date PK
  }
  unit_measure["単位 production.unit_measure"] {
    text unit_measure_code PK
    text name UK
  }
  tax_category["税区分 sales.tax_category"]
  product_model |o--o{ product : "product_model_id"
  product_subcategory ||--o{ product : "product_subcategory_id"
  unit_measure |o--o{ product : "size_unit_measure_code"
  tax_category ||--o{ product : "tax_category_code"
  unit_measure ||--o{ product : "unit_measure_code"
  unit_measure |o--o{ product : "weight_unit_measure_code"
  product ||--o{ product_cost_history : "product_id"
  product ||--o{ product_list_price_history : "product_id"
  product_category ||--o{ product_subcategory : "product_category_id"
```

商品は、販売、サイズ、重量の単位として `unit_measure` を 3 回参照します。

## 価格、特売、税

```mermaid
erDiagram
  price_list["価格表 sales.price_list"] {
    bigint price_list_id PK
    text price_list_code UK
    char currency_code FK
  }
  price_list_item["仕切価格 sales.price_list_item"] {
    bigint price_list_id PK, FK
    bigint product_id PK, FK
    date start_date PK
  }
  special_offer["特売 sales.special_offer"] {
    bigint special_offer_id PK
    text special_offer_code UK
  }
  special_offer_product["特売の対象商品 sales.special_offer_product"] {
    bigint special_offer_id PK, FK
    bigint product_id PK, FK
  }
  tax_category["税区分 sales.tax_category"] {
    text tax_category_code PK
  }
  sales_tax_rate["税率 sales.sales_tax_rate"] {
    bigint sales_tax_rate_id PK
    text tax_category_code FK
  }
  currency["通貨 sales.currency"]
  product["商品 production.product"]
  currency ||--o{ price_list : "currency_code"
  price_list ||--o{ price_list_item : "price_list_id"
  product ||--o{ price_list_item : "product_id"
  tax_category ||--o{ sales_tax_rate : "tax_category_code"
  product ||--o{ special_offer_product : "product_id"
  special_offer ||--o{ special_offer_product : "special_offer_id"
```

## 得意先

```mermaid
erDiagram
  store["店舗 sales.store"] {
    bigint business_entity_id PK, FK
    char corporate_number UK
    bigint sales_person_id FK
  }
  customer["得意先の取引口座 sales.customer"] {
    bigint customer_id PK
    bigint store_id FK, UK
    bigint territory_id FK
    text account_number UK
    bigint parent_customer_id FK
    bigint price_list_id FK
    text payment_term_code FK
    char currency_code FK
  }
  customer_payer_alias["振込名義 ar.customer_payer_alias"] {
    bigint customer_id PK, FK
    text payer_name PK
  }
  currency["通貨 sales.currency"]
  payment_term["支払条件 finance.payment_term"]
  price_list["価格表 sales.price_list"]
  sales_territory["テリトリー sales.sales_territory"]
  business_entity["ビジネスエンティティ person.business_entity"]
  sales_person["営業担当者 sales.sales_person"]
  customer ||--o{ customer_payer_alias : "customer_id"
  currency ||--o{ customer : "currency_code"
  customer |o--o{ customer : "parent_customer_id"
  payment_term ||--o{ customer : "payment_term_code"
  price_list ||--o{ customer : "price_list_id"
  store ||--o| customer : "store_id"
  sales_territory ||--o{ customer : "territory_id"
  business_entity ||--o| store : "business_entity_id"
  sales_person |o--o{ store : "sales_person_id"
```

`customer.parent_customer_id` は、親会社にあたる得意先を参照します。

得意先の住所は、`store` と `business_entity_address` を `business_entity_id` で結合して取得します。両者を直接結ぶ外部キーはなく、どちらも `business_entity` を参照します。

## 受注

受注は、得意先の現在の値とは別に、受注時点のテリトリー、営業担当者、価格表、支払条件を参照します。

```mermaid
erDiagram
  sales_order_header["受注 sales.sales_order_header"] {
    bigint sales_order_id PK
    text sales_order_number UK
    bigint customer_id FK
    bigint sales_person_id FK
    bigint territory_id FK
    bigint price_list_id FK
    text payment_term_code FK
    bigint bill_to_address_id FK
    bigint ship_to_address_id FK
    char currency_code FK
    bigint currency_rate_id FK
  }
  sales_order_detail["受注明細 sales.sales_order_detail"] {
    bigint sales_order_id FK
    bigint sales_order_detail_id PK
    bigint product_id FK
    bigint special_offer_id FK
    bigint location_id FK
    text unit_measure_code FK
    text tax_category_code FK
  }
  sales_order_status_history["受注の状態履歴 sales.sales_order_status_history"] {
    bigint sales_order_status_history_id PK
    bigint sales_order_id FK
  }
  location["物流センター production.location"]
  product["商品 production.product"]
  special_offer_product["特売の対象商品 sales.special_offer_product"]
  tax_category["税区分 sales.tax_category"]
  unit_measure["単位 production.unit_measure"]
  address["住所 person.address"]
  currency["通貨 sales.currency"]
  currency_rate["為替レート sales.currency_rate"]
  customer["得意先の取引口座 sales.customer"]
  payment_term["支払条件 finance.payment_term"]
  price_list["価格表 sales.price_list"]
  sales_person["営業担当者 sales.sales_person"]
  sales_territory["テリトリー sales.sales_territory"]
  location ||--o{ sales_order_detail : "location_id"
  product ||--o{ sales_order_detail : "product_id"
  sales_order_header ||--|{ sales_order_detail : "sales_order_id"
  special_offer_product ||--o{ sales_order_detail : "special_offer_id, product_id"
  tax_category ||--o{ sales_order_detail : "tax_category_code"
  unit_measure ||--o{ sales_order_detail : "unit_measure_code"
  address ||--o{ sales_order_header : "bill_to_address_id"
  currency ||--o{ sales_order_header : "currency_code"
  currency_rate |o--o{ sales_order_header : "currency_rate_id"
  customer ||--o{ sales_order_header : "customer_id"
  payment_term ||--o{ sales_order_header : "payment_term_code"
  price_list ||--o{ sales_order_header : "price_list_id"
  sales_person |o--o{ sales_order_header : "sales_person_id"
  address ||--o{ sales_order_header : "ship_to_address_id"
  sales_territory ||--o{ sales_order_header : "territory_id"
  sales_order_header ||--|{ sales_order_status_history : "sales_order_id"
```

受注明細は、`special_offer_id` と `product_id` の組で `special_offer_product` を参照します。このため、特売の対象ではない商品に、その特売を適用した明細は登録できません。

## 出荷と返品

```mermaid
erDiagram
  shipment_header["出荷 fulfillment.shipment_header"] {
    bigint shipment_id PK
    text shipment_number UK
    bigint sales_order_id FK
    bigint location_id FK
    bigint ship_to_address_id FK
    bigint ship_method_id FK
  }
  shipment_detail["出荷明細 fulfillment.shipment_detail"] {
    bigint shipment_detail_id PK
    bigint shipment_id FK
    bigint sales_order_detail_id FK
    bigint product_id FK
  }
  sales_return_header["返品 fulfillment.sales_return_header"] {
    bigint sales_return_id PK
    text return_number UK
    bigint customer_id FK
    bigint shipment_id FK
  }
  sales_return_detail["返品明細 fulfillment.sales_return_detail"] {
    bigint sales_return_detail_id PK
    bigint sales_return_id FK
    bigint shipment_detail_id FK
  }
  location["物流センター production.location"] {
    bigint location_id PK
    text location_code UK
    text name UK
    bigint state_province_id FK
  }
  ship_method["運送方法 purchasing.ship_method"] {
    bigint ship_method_id PK
    text ship_method_code UK
    text name UK
  }
  customer["得意先の取引口座 sales.customer"]
  product["商品 production.product"]
  sales_order_detail["受注明細 sales.sales_order_detail"]
  sales_order_header["受注 sales.sales_order_header"]
  address["住所 person.address"]
  state_province["都道府県・州 person.state_province"]
  sales_return_header ||--|{ sales_return_detail : "sales_return_id"
  shipment_detail ||--o{ sales_return_detail : "shipment_detail_id"
  customer ||--o{ sales_return_header : "customer_id"
  shipment_header ||--o{ sales_return_header : "shipment_id"
  product ||--o{ shipment_detail : "product_id"
  sales_order_detail ||--o{ shipment_detail : "sales_order_detail_id"
  shipment_header ||--|{ shipment_detail : "shipment_id"
  location ||--o{ shipment_header : "location_id"
  sales_order_header ||--o{ shipment_header : "sales_order_id"
  ship_method |o--o{ shipment_header : "ship_method_id"
  address ||--o{ shipment_header : "ship_to_address_id"
  state_province ||--o{ location : "state_province_id"
```

## 請求

```mermaid
erDiagram
  billing_run["締め請求の実行 billing.billing_run"] {
    bigint billing_run_id PK
    text run_number UK
  }
  invoice_header["請求書・赤伝 billing.invoice_header"] {
    bigint invoice_id PK
    text invoice_number UK
    bigint customer_id FK
    bigint bill_to_address_id FK
    bigint billing_run_id FK
    bigint original_invoice_id FK
    bigint sales_return_id FK
    char currency_code FK
    bigint currency_rate_id FK
  }
  invoice_detail["請求明細 billing.invoice_detail"] {
    bigint invoice_detail_id PK
    bigint invoice_id FK
    bigint shipment_detail_id FK
    bigint sales_return_detail_id FK
    bigint product_id FK
    text tax_category_code FK
  }
  invoice_tax_summary["税率別集計 billing.invoice_tax_summary"] {
    bigint invoice_id PK, FK
    text tax_category_code PK, FK
    numeric tax_rate PK
  }
  product["商品 production.product"]
  sales_return_detail["返品明細 fulfillment.sales_return_detail"]
  shipment_detail["出荷明細 fulfillment.shipment_detail"]
  tax_category["税区分 sales.tax_category"]
  address["住所 person.address"]
  currency["通貨 sales.currency"]
  currency_rate["為替レート sales.currency_rate"]
  customer["得意先の取引口座 sales.customer"]
  sales_return_header["返品 fulfillment.sales_return_header"]
  invoice_header ||--|{ invoice_detail : "invoice_id"
  product |o--o{ invoice_detail : "product_id"
  sales_return_detail |o--o{ invoice_detail : "sales_return_detail_id"
  shipment_detail |o--o{ invoice_detail : "shipment_detail_id"
  tax_category ||--o{ invoice_detail : "tax_category_code"
  address ||--o{ invoice_header : "bill_to_address_id"
  billing_run |o--o{ invoice_header : "billing_run_id"
  currency ||--o{ invoice_header : "currency_code"
  currency_rate |o--o{ invoice_header : "currency_rate_id"
  customer ||--o{ invoice_header : "customer_id"
  invoice_header |o--o{ invoice_header : "original_invoice_id"
  sales_return_header |o--o{ invoice_header : "sales_return_id"
  invoice_header ||--|{ invoice_tax_summary : "invoice_id"
  tax_category ||--o{ invoice_tax_summary : "tax_category_code"
```

請求書と受注の間に直接の参照は存在しません。請求書から受注を特定する場合は、`invoice_detail` → `shipment_detail` → `sales_order_detail` の順に結合します。

`invoice_header.original_invoice_id` (赤伝の元請求書) は、都度請求の赤伝にのみ設定されます。締め請求の赤伝は複数の返品を集約するため、NULL です。元請求書を特定する場合は、赤伝の `invoice_detail` → `sales_return_detail` → `shipment_detail` の順に結合します。その後、同じ出荷明細を参照する請求書の `invoice_detail` を検索します。

## 入金と消込

```mermaid
erDiagram
  receipt["入金 ar.receipt"] {
    bigint receipt_id PK
    text receipt_number UK
    bigint customer_id FK
    char currency_code FK
  }
  receipt_application["消込 ar.receipt_application"] {
    bigint receipt_application_id PK
    bigint receipt_id FK
    bigint invoice_id FK
    bigint reverses_application_id FK, UK
  }
  currency["通貨 sales.currency"]
  customer["得意先の取引口座 sales.customer"]
  invoice_header["請求書・赤伝 billing.invoice_header"]
  currency ||--o{ receipt : "currency_code"
  customer |o--o{ receipt : "customer_id"
  invoice_header |o--o{ receipt_application : "invoice_id"
  receipt ||--o{ receipt_application : "receipt_id"
  receipt_application |o--o| receipt_application : "reverses_application_id"
```

`receipt.customer_id` は、得意先を特定するまで NULL です。`receipt_application.invoice_id` は、前受金と仮受金の場合に NULL です。`reverses_application_id` は、取消の対象となる消込を参照します。

## 会計、通貨、データ連携

```mermaid
erDiagram
  company["自社 finance.company"] {
    text company_code PK
    char functional_currency_code FK
  }
  payment_term["支払条件 finance.payment_term"] {
    text payment_term_code PK
  }
  fiscal_period["会計期間 finance.fiscal_period"] {
    smallint fiscal_year PK
    smallint fiscal_period PK
    date start_date UK
  }
  currency["通貨 sales.currency"] {
    char currency_code PK
    text name UK
  }
  currency_rate["為替レート sales.currency_rate"] {
    bigint currency_rate_id PK
    char from_currency_code FK
    char to_currency_code FK
  }
  outbox_event["ドメインイベント integration.outbox_event"] {
    uuid event_id PK
  }
  idempotency_key["API の登録リクエスト integration.idempotency_key"] {
    text idempotency_key PK
    text principal PK
  }
  currency ||--o{ company : "functional_currency_code"
  currency ||--o{ currency_rate : "from_currency_code"
  currency ||--o{ currency_rate : "to_currency_code"
```

`fiscal_period` は、外部キーで参照されることも、参照することもありません。出荷の計上日がどの会計期間に属するかは、API が日付で判定します。`integration` の 2 テーブルも外部キーを持たず、`outbox_event` は対象の業務キーを文字列で保持します。
