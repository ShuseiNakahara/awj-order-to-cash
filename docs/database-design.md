# データベース設計

本リポジトリのスキーマは、Microsoft のサンプルデータベース AdventureWorks に、日本の企業間取引と、受注より後の業務 (出荷、請求、入金) を加えたものです。AdventureWorks にあるテーブルは、スキーマの分け方、名前、列、正規化をできる限り原典のまま使用しています。

本文書は、SQL ファイルを読まずにスキーマの妥当性を判断できるように、全テーブルの役割、AdventureWorks との差分、差分の理由を記載します。業務の流れと概念データモデルは[ドメインモデル](domain-model.md)、業務用語は[用語集](glossary.md)、全テーブルのキーと関係を示す ER 図は[論理データモデル](logical-data-model.md)に記載しています。

比較対象の AdventureWorks は、Microsoft が [sql-server-samples](https://github.com/microsoft/sql-server-samples) で公開している OLTP 版のインストールスクリプト (`instawdb.sql`) です。テーブル数と列は、2026年12月22日に取得した同スクリプトから数えています。

## 要点

| 区分                  | テーブル数 | 内容                                                                                                            |
| --------------------- | ---------- | --------------------------------------------------------------------------------------------------------------- |
| 全体                  | 57         | 10 スキーマで構成する。AdventureWorks は 6 スキーマ、71 テーブルである                                          |
| AdventureWorks に由来 | 37         | 1 テーブルが原典の 1 テーブルに対応する。21 テーブルは列の構成もほぼ同じで、16 テーブルは列を追加または省略した |
| 追加                  | 20         | 出荷、返品、請求、入金、消込と、価格表、税区分、支払条件、会計期間、データ連携など                              |
| 不採用                | 34         | AdventureWorks のうち、製造、購買、在庫、採用と給与、個人顧客向けの機能など                                     |

## 設計方針

### 原典から変えてよい場合の理由

AdventureWorks にあるテーブルと列は、原典の名前と構造で持ちます。変更は、次のいずれかの理由がある場合に限ります。この規則を採用した経緯は [ADR-0002](decisions/0002-follow-adventureworks-schema.md) に記載しています。

| 理由                             | 例                                                                    |
| -------------------------------- | --------------------------------------------------------------------- |
| SQL Server 固有の機能である      | `rowguid`、`hierarchyid`、`money`、`geography`、`XML`、計算列、独自型 |
| 本プロジェクトの目的に必要である | 業務キー、監査列、文字列の状態値、受注より後の業務、CDC と outbox     |
| 日本の商習慣に由来する           | 仕切価格、締め請求、消費税、カナ、法人番号、振込名義                  |

受注から入金までの業務が使用しないテーブルと列は、作成していません。空のテーブルを残すと、データが欠落しているのか、使用していないのかを下流で区別できないためです。

### 「マスタ」というスキーマを設けない理由

日本の業務システムの設計書では、テーブルを「マスタ」と「トランザクション」に二分することがあります。本スキーマはこの分類を使用せず、AdventureWorks と同じく業務の領域 (人、製品、販売など) で分けています。

二分法では、性質の異なるテーブルが同じ「マスタ」に入ります。次の 4 テーブルは、いずれも「マスタ」と呼ばれ得るものですが、時間の持ち方と管理する部門が異なります。

| テーブル                | 時間の持ち方                           | 管理する部門 |
| ----------------------- | -------------------------------------- | ------------ |
| `sales.customer`        | 現在の値だけを持ち、変更時に上書きする | 営業、与信   |
| `sales.price_list_item` | 有効期間ごとに行を追加する             | 営業         |
| `sales.currency_rate`   | 銀行営業日ごとに行を追加する           | 経理         |
| `person.country_region` | ほとんど変わらない                     | (初期データ) |

履歴をどう取得するか、誰に変更の理由を尋ねるかは、テーブルごとに判断する必要があります。その判断に使用する情報は、[データエンジニアリング](data-engineering.md#4-変更される属性の履歴-scd)に記載しています。

## スキーマの構成

| スキーマ          | 内容                                                    | AdventureWorks のテーブル数 | 採用   | 追加   | 合計   |
| ----------------- | ------------------------------------------------------- | --------------------------- | ------ | ------ | ------ |
| `person`          | 人、店舗と社員に共通する ID、住所、連絡先、国と都道府県 | 13                          | 12     | 0      | 12     |
| `human_resources` | 社員、部署                                              | 6                           | 3      | 0      | 3      |
| `production`      | 商品、商品分類、原価と定価の履歴、物流センター          | 25                          | 8      | 0      | 8      |
| `purchasing`      | 運送方法                                                | 5                           | 1      | 0      | 1      |
| `sales`           | 得意先、テリトリー、通貨、税率、価格表、特売、受注      | 19                          | 13     | 4      | 17     |
| (`dbo`)           | データベースの版、エラーの記録                          | 3                           | 0      | —      | —      |
| `finance`         | 自社、会計期間、支払条件                                | —                           | —      | 3      | 3      |
| `fulfillment`     | 出荷、返品                                              | —                           | —      | 4      | 4      |
| `billing`         | 請求書、赤伝、締め請求の実行記録                        | —                           | —      | 4      | 4      |
| `ar`              | 入金、消込、振込名義                                    | —                           | —      | 3      | 3      |
| `integration`     | ドメインイベントの outbox、API の重複送信の防止         | —                           | —      | 2      | 2      |
| **合計**          |                                                         | **71**                      | **37** | **20** | **57** |

伝票は、業務の順に前の段階を参照します。

```mermaid
flowchart LR
  SO["sales<br/>sales_order_header / detail"] --> SH["fulfillment<br/>shipment_header / detail"]
  SH --> RT["fulfillment<br/>sales_return_header / detail"]
  SH --> IV["billing<br/>invoice_header / detail"]
  RT --> IV
  IV --> AR["ar<br/>receipt_application"]
  RC["ar<br/>receipt"] --> AR
```

追加した伝票も、AdventureWorks の `SalesOrderHeader` / `SalesOrderDetail` に合わせ、ヘッダを `_header`、明細を `_detail` と命名しています。

## 人と店舗の表現: BusinessEntity

AdventureWorks に慣れていない読者にとって、最も分かりにくいのは `person` スキーマです。具体例で説明します。

「サンプルサイクル東京」という店舗に、経理担当の山田さんがいるとします。住所や連絡先は、店舗と人の両方にあります。そこで AdventureWorks は、両者に共通する ID だけを持つテーブル `business_entity` を用意しています。店舗 (`store`) と人 (`person`) は、その ID を主キーとして共有します。

| 対象     | `business_entity` | 詳細を持つテーブル     | 連絡先・住所                                               |
| -------- | ----------------- | ---------------------- | ---------------------------------------------------------- |
| 店舗     | 101               | `sales.store` の 101   | `business_entity_address` が、101 と本社の住所を結び付ける |
| 山田さん | 102               | `person.person` の 102 | `email_address`、`person_phone` が 102 の連絡先を持つ      |

山田さんが店舗の経理担当であることは、`business_entity_contact` の 1 行 (101, 102, `Accounting Manager`) で表します。

社員も同じ仕組みを使用します。営業担当者は、`person` → `employee` → `sales_person` の 3 テーブルに、同じ ID の行を 1 行ずつ持ちます。このため、受注の `sales_person_id` は、そのまま `person.business_entity_id` と結合できます。

```mermaid
erDiagram
  business_entity ||--o| person : "ID を共有"
  business_entity ||--o| store : "ID を共有"
  person ||--o| employee : "ID を共有"
  employee ||--o| sales_person : "ID を共有"
  store ||--o| customer : "取引口座"
  business_entity ||--o{ business_entity_address : ""
  address ||--o{ business_entity_address : ""
  address_type ||--o{ business_entity_address : "Billing / Shipping"
  business_entity ||--o{ business_entity_contact : ""
  person ||--o{ business_entity_contact : ""
  contact_type ||--o{ business_entity_contact : ""
```

店舗と得意先は別のテーブルです。`store` は取引先の企業そのもの (名称、法人番号、担当営業)、`customer` は AWJ がその企業に開設した取引口座 (得意先コード、与信限度額、支払条件、価格表) を表します。

本社が請求先と納品先を兼ねる場合、`business_entity_address` に `Billing` と `Shipping` の 2 行を持ちます。住所の種類で絞り込まずに得意先と結合すると行が複製されるため、注意が必要です。

## 全テーブルに共通する差分

| 観点       | AdventureWorks                     | AWJ                                                                        | 理由                                                                                                        |
| ---------- | ---------------------------------- | -------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| 名前       | PascalCase                         | snake_case                                                                 | PostgreSQL では、大文字を含む名前は引用符で囲まなければ参照できない                                         |
| 主キー     | `int` の連番                       | `bigint` の連番 (サロゲートキー)。API が登録するテーブルでは 50 ずつ増やす | 上限 (`int` は約 21 億) を気にせず連番を使い続けられる。増分の理由は[次節](#orm-を前提とした設計)に記載する |
| 業務キー   | 一部のみ (`ProductNumber` など)    | 得意先、社員、住所、特売、伝票などに `UNIQUE` の業務キーを追加             | 環境を再構築するとサロゲートキーは変わる。下流は業務キーで結合する                                          |
| 監査列     | `ModifiedDate` のみ                | `created_at`、`created_by`、`updated_at`、`updated_by`、`row_version`      | 増分抽出の基準時刻、変更者の追跡、同時更新の検出に使用する。API が値を設定する                              |
| 行の識別子 | `rowguid`                          | なし                                                                       | SQL Server のレプリケーション用の列である                                                                   |
| 金額       | `money` 型                         | `numeric`                                                                  | `money` は SQL Server 固有の型である。精度を明示し、下流で `DECIMAL` に変換しやすくする                     |
| 日付と時刻 | `datetime`                         | 業務日付は `date`、処理時刻は `timestamptz` (UTC)                          | 「いつ発生したか」と「いつ記録したか」を区別する                                                            |
| 状態値     | `tinyint` のコード (受注は 1〜6)   | `text` と `CHECK` (`CONFIRMED` など)                                       | CDC やレイクハウスで、コード表なしに意味を読める                                                            |
| 計算列     | 合計額、受注番号などを計算列で定義 | 値として格納する                                                           | 論理レプリケーションは生成列を送信しない (PostgreSQL 16)。値として持てば CDC のメッセージに含まれる         |
| 名称       | 英語                               | 日本語。商品、分類、国、都道府県は英語名 (`name_en`) も持つ                | 国内の業務システムである                                                                                    |

有効期間は、AdventureWorks に倣って `start_date` と `end_date` で表し、**終了日を期間に含みます**。3月31日まで有効な価格の `end_date` は3月31日であり、次の価格の `start_date` は4月1日です。`end_date` が NULL の行は、現在も有効です。

### ORM を前提とした設計

API は、テーブルを Hibernate のエンティティに対応させて読み書きします ([ADR-0001](decisions/0001-use-java-for-api-and-python-for-simulator.md))。次の設計は、この前提によるものです。

| 設計                                                                                                | 理由                                                                                                                                                                                       |
| --------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| API が登録するテーブルの連番は、50 ずつ増える (`INCREMENT BY 50`)                                   | Hibernate は、シーケンスを 1 回呼び出すごとに 50 件分の番号を確保し、複数の行をまとめて登録する。番号には欠番が生じる                                                                      |
| `row_version` を同時更新の検出に使用する                                                            | JPA の `@Version` に対応する。API は同じ値を `ETag` として公開する                                                                                                                         |
| `person.person`、`human_resources.employee`、`sales.sales_person`、`sales.store` は監査列を持たない | 主キーを `person.business_entity` と共有し、クラスの継承に対応する。1 つの対象の版数と更新時刻を、継承元の 1 行で管理する。AdventureWorks では、それぞれのテーブルが `ModifiedDate` を持つ |
| `ar.customer_payer_alias` と `billing.invoice_tax_summary` は監査列を持たない                       | 得意先と請求書の一部であり、単独では変更しない。変更は親の監査列に記録する                                                                                                                 |
| 監査列の設定、状態の検証、履歴の記録に、トリガーを使用しない                                        | 規則をエンティティに集約する。トリガーが値を変更すると、API が保持する値と一致しなくなる                                                                                                   |

## テーブル一覧

テーブル間の関係は、[論理データモデル](logical-data-model.md)に図示しています。「原典との関係」列の分類は次のとおりです。

- **ほぼ同じ**: 差分は、前節の共通事項と、業務キーや補助列の追加だけである
- **変更**: 列の追加または省略がある。内容は[次節](#列を変更した-16-テーブル)に記載する
- **追加**: AdventureWorks に対応するテーブルがない

明細などの業務キーは、親の業務キーとの組で表します (データベースの一意制約は、親のサロゲートキーとの組です)。「—」は、業務キーを持たないテーブルです。

### person

| テーブル                  | 1 行の単位                          | 業務キー                                       | 原典との関係 |
| ------------------------- | ----------------------------------- | ---------------------------------------------- | ------------ |
| `business_entity`         | 店舗または人                        | —                                              | ほぼ同じ     |
| `person`                  | 人 (店舗の担当者、社員、営業担当者) | — (社員は `employee_number`)                   | 変更         |
| `email_address`           | 人 × メールアドレス                 | —                                              | ほぼ同じ     |
| `person_phone`            | 人 × 電話番号 × 種類                | —                                              | ほぼ同じ     |
| `phone_number_type`       | 電話番号の種類                      | `name`                                         | ほぼ同じ     |
| `business_entity_contact` | 店舗 × 担当者 × 役割                | —                                              | ほぼ同じ     |
| `contact_type`            | 担当者の役割 (経理担当など)         | `name`                                         | ほぼ同じ     |
| `address`                 | 住所                                | `address_code`                                 | 変更         |
| `address_type`            | 住所の用途 (`Billing`、`Shipping`)  | `name`                                         | ほぼ同じ     |
| `business_entity_address` | 店舗 × 住所 × 用途                  | (`address_code`, 用途の `name`)                | ほぼ同じ     |
| `country_region`          | 国                                  | `country_region_code` (ISO 3166-1)             | ほぼ同じ     |
| `state_province`          | 都道府県・州                        | (`country_region_code`, `state_province_code`) | 変更         |

### human_resources

| テーブル                      | 1 行の単位             | 業務キー                                         | 原典との関係 |
| ----------------------------- | ---------------------- | ------------------------------------------------ | ------------ |
| `employee`                    | 社員                   | `employee_number`                                | 変更         |
| `department`                  | 部署                   | `name`                                           | ほぼ同じ     |
| `employee_department_history` | 社員 × 部署 × 有効期間 | (`employee_number`, 部署の `name`, `start_date`) | 変更         |

### production と purchasing

| テーブル                                | 1 行の単位                                  | 業務キー                         | 原典との関係 |
| --------------------------------------- | ------------------------------------------- | -------------------------------- | ------------ |
| `production.product`                    | 商品 (SKU)                                  | `product_number`                 | 変更         |
| `production.product_model`              | 商品モデル (色とサイズの違いをまとめた単位) | `product_model_code`             | 変更         |
| `production.product_subcategory`        | 商品サブカテゴリ                            | `subcategory_code`               | ほぼ同じ     |
| `production.product_category`           | 商品カテゴリ                                | `category_code`                  | ほぼ同じ     |
| `production.product_cost_history`       | 商品 × 有効期間                             | (`product_number`, `start_date`) | ほぼ同じ     |
| `production.product_list_price_history` | 商品 × 有効期間                             | (`product_number`, `start_date`) | ほぼ同じ     |
| `production.unit_measure`               | 数量、サイズ、重量の単位                    | `unit_measure_code`              | ほぼ同じ     |
| `production.location`                   | 物流センター                                | `location_code`                  | 変更         |
| `purchasing.ship_method`                | 運送方法                                    | `ship_method_code`               | 変更         |

### sales

| テーブル                     | 1 行の単位                            | 業務キー                                                         | 原典との関係 |
| ---------------------------- | ------------------------------------- | ---------------------------------------------------------------- | ------------ |
| `customer`                   | 得意先の取引口座                      | `account_number`                                                 | 変更         |
| `store`                      | 得意先の企業                          | `corporate_number` (海外は NULL)                                 | 変更         |
| `sales_person`               | 営業担当者                            | (社員の `employee_number`)                                       | 変更         |
| `sales_person_quota_history` | 営業担当者 × 目標の設定日             | (`employee_number`, `quota_date`)                                | ほぼ同じ     |
| `sales_territory`            | 営業テリトリー                        | `territory_code`                                                 | 変更         |
| `sales_territory_history`    | 営業担当者 × テリトリー × 有効期間    | (`employee_number`, `territory_code`, `start_date`)              | ほぼ同じ     |
| `currency`                   | 通貨                                  | `currency_code` (ISO 4217)                                       | ほぼ同じ     |
| `currency_rate`              | 通貨の組 × 日                         | (`currency_rate_date`, `from_currency_code`, `to_currency_code`) | ほぼ同じ     |
| `sales_tax_rate`             | 税区分 × 有効期間                     | (`tax_category_code`, `start_date`)                              | 変更         |
| `tax_category`               | 税区分 (標準、軽減、非課税、輸出免税) | `tax_category_code`                                              | 追加         |
| `price_list`                 | 価格表                                | `price_list_code`                                                | 追加         |
| `price_list_item`            | 価格表 × 商品 × 有効期間              | (`price_list_code`, `product_number`, `start_date`)              | 追加         |
| `special_offer`              | 特売 (数量値引、処分値引など)         | `special_offer_code`                                             | ほぼ同じ     |
| `special_offer_product`      | 特売 × 対象商品                       | (`special_offer_code`, `product_number`)                         | ほぼ同じ     |
| `sales_order_header`         | 受注                                  | `sales_order_number`                                             | 変更         |
| `sales_order_detail`         | 受注明細                              | (`sales_order_number`, `line_number`)                            | 変更         |
| `sales_order_status_history` | 受注の状態の変化 1 回 (追記専用)      | —                                                                | 追加         |

### finance、fulfillment、billing、ar、integration

すべて AdventureWorks に対応するテーブルがない、追加のテーブルです。

| テーブル                          | 1 行の単位                                         | 業務キー                                            |
| --------------------------------- | -------------------------------------------------- | --------------------------------------------------- |
| `finance.company`                 | 自社 (1 行のみ)                                    | `company_code`                                      |
| `finance.fiscal_period`           | 会計期間 (月)                                      | (`fiscal_year`, `fiscal_period`)                    |
| `finance.payment_term`            | 支払条件 (締日、支払月、支払日)                    | `payment_term_code`                                 |
| `fulfillment.shipment_header`     | 出荷                                               | `shipment_number`                                   |
| `fulfillment.shipment_detail`     | 出荷 × 受注明細                                    | (`shipment_number`, `line_number`)                  |
| `fulfillment.sales_return_header` | 返品                                               | `return_number`                                     |
| `fulfillment.sales_return_detail` | 返品 × 出荷明細                                    | (`return_number`, `line_number`)                    |
| `billing.billing_run`             | 締め請求の実行 1 回                                | `run_number`                                        |
| `billing.invoice_header`          | 請求書または赤伝                                   | `invoice_number`                                    |
| `billing.invoice_detail`          | 請求明細 (出荷明細、返品明細、調整のいずれか 1 行) | (`invoice_number`, `line_number`)                   |
| `billing.invoice_tax_summary`     | 請求書 × 税率                                      | (`invoice_number`, `tax_category_code`, `tax_rate`) |
| `ar.receipt`                      | 入金                                               | `receipt_number`                                    |
| `ar.receipt_application`          | 消込 1 件 (追記専用)                               | —                                                   |
| `ar.customer_payer_alias`         | 得意先 × 振込名義                                  | (`account_number`, `payer_name`)                    |
| `integration.outbox_event`        | ドメインイベント                                   | `event_id` (UUID)                                   |
| `integration.idempotency_key`     | API の登録リクエスト 1 件                          | (`principal`, `idempotency_key`)                    |

未回収額を持つ列やビューはありません。請求書の `total_due` から、消込の `applied_amount` の合計を引いて算出します。

## 列を変更した 16 テーブル

`rowguid` など、[全テーブルに共通する差分](#全テーブルに共通する差分)は省略します。

### 人、住所、組織

| テーブル                                      | 追加した列                                       | 省略・変更した列                                                                                                                                                                                                                                      |
| --------------------------------------------- | ------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `person.person`                               | 姓と名のカナ                                     | 敬称、ミドルネーム、接尾辞、メール配信の可否、XML の属性を省略。人の種類は、店舗の担当者 (`SC`)、社員 (`EM`)、営業担当者 (`SP`) に限定                                                                                                                |
| `person.address`                              | `address_code` (業務キー)、`address_name` (宛名) | 位置情報 (`geography` 型) を省略                                                                                                                                                                                                                      |
| `person.state_province`                       | 英語名、`area_name` (地方区分)                   | 州を持たない国を示すフラグを省略。日本のコードは JIS の都道府県コード                                                                                                                                                                                 |
| `human_resources.employee`                    | `employee_number`                                | 国民 ID、生年月日、性別、婚姻状況、給与区分、休暇と病欠の時間を省略。業務に使用しない個人情報を持たないためである。上司は `OrganizationNode` (`hierarchyid` 型) に代えて `manager_id` で表す。`login_id` には、認証基盤の利用者 ID (`sub`) を格納する |
| `human_resources.employee_department_history` |                                                  | 勤務シフトを省略                                                                                                                                                                                                                                      |
| `production.location`                         | `location_code`、所在地の都道府県                | 工場内の工程の場所から、物流センターに意味を変更。原価率と稼働できる時間を省略                                                                                                                                                                        |
| `sales.sales_territory`                       | `territory_code`                                 | 売上と原価の累計 (`SalesYTD` など) を省略。集計値は下流で算出する。`Group` は SQL の予約語であるため `group_name` に変更。複数の国を担当するテリトリーでは国が NULL                                                                                   |
| `sales.sales_person`                          |                                                  | 賞与、歩合率、売上の累計を省略                                                                                                                                                                                                                        |

### 商品と価格

| テーブル                   | 追加した列                           | 省略・変更した列                                                                                                                                                                                               |
| -------------------------- | ------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `production.product`       | JAN コード、英語名、販売単位、税区分 | 内製区分、完成品区分、安全在庫、発注点、製造日数を省略。製造と在庫の業務で使用する列である                                                                                                                     |
| `production.product_model` | `product_model_code`、英語名         | カタログの説明と製造手順 (`XML` 型) を省略                                                                                                                                                                     |
| `purchasing.ship_method`   | `ship_method_code`                   | 基本料金と重量単価を省略。送料は請求していない                                                                                                                                                                 |
| `sales.sales_tax_rate`     | 税区分、有効期間                     | 州ごとの税率から、税区分ごとの税率に変更。日本の消費税率は都道府県で変わらず、品目の区分と日付で決まる (2019年10月1日に標準税率を 8% から 10% へ改定、2027年4月1日から2029年3月31日まで軽減税率を 1% へ引下げ) |

### 得意先と受注

| テーブル                   | 追加した列                                                                                                 | 省略・変更した列                                                                                                                            |
| -------------------------- | ---------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| `sales.store`              | カナ、法人番号、得意先区分                                                                                 | 店舗の属性 (`XML` 型) を省略                                                                                                                |
| `sales.customer`           | 親会社、価格表、支払条件、通貨、税の扱い、与信限度額、与信の状態、請求書の送付方法、取引開始日、有効フラグ | 個人顧客 (`PersonID`) を省略し、`store_id` を必須に変更。AWJ の得意先は法人だけである                                                       |
| `sales.sales_order_header` | 受注経路、取消理由、価格表、支払条件、通貨、換算レートの値                                                 | 出荷日と運送方法を出荷のテーブルへ移動。送料、クレジットカード、オンライン注文の区分を省略。改訂番号は、共通の `row_version` が代わりになる |
| `sales.sales_order_detail` | 行番号、納期、出荷済み数量、取消数量、出荷元、単位、定価、税区分、税率、明細の状態                         | 追跡番号を出荷のテーブルへ移動。主キーを `sales_order_detail_id` だけに変更。出荷明細から 1 列で参照できる                                  |

受注の `due_date` は **納期** です。請求書にも `due_date` がありますが、こちらは支払期日を示します。どちらも原典と会計の慣用に従った名前であるため、下流で統合する際は区別してください。

受注は `currency_rate_id` で為替レートの行を参照し、換算に使用した値も `exchange_rate_to_jpy` に持ちます。後日レートの行が訂正されても、受注の円換算額は変わりません。

### 値引と特売

受注明細は、原典と同じく特売 (`special_offer_product`) を必ず参照します。値引がない明細は、値引率 0% の特売 `NO_DISCOUNT` を参照します。全商品が `NO_DISCOUNT` の対象です。

API は、注文日と数量の条件を満たす特売のうち、値引率が最大のものを適用します。営業担当者が値引率を指定した場合は、その値を優先し、`NO_DISCOUNT` を参照します。したがって、値引の種類は次のように判別できます。

| `special_offer_code` | `unit_price_discount` | 意味                       |
| -------------------- | --------------------- | -------------------------- |
| `NO_DISCOUNT`        | 0                     | 値引なし                   |
| `NO_DISCOUNT`        | 0 より大きい          | 営業担当者による個別の値引 |
| 上記以外             | 特売の値引率          | 特売の適用                 |

## 追加した 20 テーブル

### 受注より後の業務

AdventureWorks の受注は、ヘッダに出荷日を 1 つだけ持ちます。このため、1 件の受注を 2 回に分けた出荷を記録できず、請求と入金に相当するテーブルもありません。

| テーブル                                                 | 追加した理由                                                                                  |
| -------------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| `fulfillment.shipment_header`、`shipment_detail`         | 1 件の受注を複数回に分けて出荷する (分納)。出荷日、計上日、ピッキング・出荷・配達の時刻を持つ |
| `fulfillment.sales_return_header`、`sales_return_detail` | 出荷した商品の返品を、出荷明細に結び付けて記録する                                            |
| `billing.billing_run`                                    | 締日ごとに実行する締め請求の記録                                                              |
| `billing.invoice_header`、`invoice_detail`               | 請求書と赤伝を 1 テーブルで持つ。赤伝の金額は負であり、単純合計で返品控除後の請求額になる     |
| `billing.invoice_tax_summary`                            | インボイス制度に従い、税額を請求書ごと・税率ごとに 1 回だけ端数処理する                       |
| `ar.receipt`、`receipt_application`                      | 入金と請求書は多対多で対応する。消込は追記専用で、取消は符号を反転した行で表す                |
| `ar.customer_payer_alias`                                | 入金明細の振込名義から、得意先を特定する                                                      |
| `sales.sales_order_status_history`                       | 受注の状態の変化を、変更した時刻と実行者とともに記録する                                      |

### 取引条件、会計、データ連携

| テーブル                              | 追加した理由                                                                                     |
| ------------------------------------- | ------------------------------------------------------------------------------------------------ |
| `sales.price_list`、`price_list_item` | 卸売では、得意先によって販売価格 (仕切価格) が異なる。定価は、原典と同じく商品と定価の履歴が持つ |
| `sales.tax_category`                  | 消費税の標準税率と軽減税率を区別する                                                             |
| `finance.company`                     | 法人名、適格請求書発行事業者の登録番号、決算月、業務日付のタイムゾーン                           |
| `finance.payment_term`                | 「月末締め翌月末払い」などの支払条件を、締日、支払月、支払日で表す                               |
| `finance.fiscal_period`               | 会計期間と締めの状態。締め後に登録した出荷は、計上日が翌期になる                                 |
| `integration.outbox_event`            | [transactional outbox](data-engineering.md#イベントを先にデータベースへ保存する理由) のイベント  |
| `integration.idempotency_key`         | API の重複登録を防ぐためのキー                                                                   |

## 業務用語とデータベースの対応

[ドメインモデル](domain-model.md)で使用する用語と、テーブル、列、状態値の対応です。

### 受注の状態

`sales.sales_order_header` の `status` に格納します。

| 状態     | `status`            |
| -------- | ------------------- |
| 下書き   | `DRAFT`             |
| 与信保留 | `CREDIT_HOLD`       |
| 確定     | `CONFIRMED`         |
| 一部出荷 | `PARTIALLY_SHIPPED` |
| 出荷済み | `SHIPPED`           |
| 完了     | `CLOSED`            |
| 取消     | `CANCELLED`         |

[許可する遷移](domain-model.md#状態遷移)は API が検証し、変化を `sales.sales_order_status_history` に記録します。

出荷 (`fulfillment.shipment_header`) は状態履歴テーブルの代わりに、時刻列 `picked_at`、`shipped_at`、`delivered_at` を保持します。累積スナップショットの構築方法を、履歴テーブル方式とマイルストーン列方式で比較可能にするための設計です。

### 消込の種別

`ar.receipt_application` の `application_type` に格納します。

| 種別             | `application_type` | `applied_amount` の符号  |
| ---------------- | ------------------ | ------------------------ |
| 請求書への充当   | `INVOICE`          | 正                       |
| 赤伝の相殺       | `CREDIT_MEMO`      | 負                       |
| 振込手数料       | `BANK_FEE`         | 正                       |
| 貸倒れ・少額差額 | `WRITE_OFF`        | 正                       |
| 前受金           | `ON_ACCOUNT`       | 正。`invoice_id` は NULL |
| 仮受金           | `SUSPENSE`         | 正。`invoice_id` は NULL |

取消の行は符号が逆になり、`reverses_application_id` で元の行を参照します。仮受金の目的が判明した場合は、`SUSPENSE` の行を取り消し、正しい種別の行を追加します。

### 売上の集計基準

[12月の売上の比較](domain-model.md#12月の売上の比較)で使用する日付と金額の列です。同じ受注と金額は、スモークテスト (`db/tests/smoke_o2c.sql`) で再現できます。

| 集計基準            | 日付                            | 金額                                                                                       |
| ------------------- | ------------------------------- | ------------------------------------------------------------------------------------------ |
| 受注                | `sales_order_header.order_date` | `sales_order_header.sub_total`                                                             |
| 出荷 (会計上の売上) | `shipment_header.posting_date`  | 列を持たない。出荷数量と受注明細の単価から[算出する](data-engineering.md#3-ファクトの粒度) |
| 請求 (税込)         | `invoice_header.invoice_date`   | `invoice_header.total_due`                                                                 |
| 入金                | `receipt.receipt_date`          | `receipt.amount`                                                                           |

### 日本の商習慣

| 商習慣                  | 実装                                                                                                                                                                                                                                                                                         |
| ----------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 仕切価格                | `sales.price_list`、`price_list_item`。得意先の価格表は `customer.price_list_id`                                                                                                                                                                                                             |
| 締め請求                | `finance.payment_term` の `closing_day` (締日)、`payment_month_offset` (支払月)、`payment_day` (支払日)。実行の記録は `billing.billing_run`                                                                                                                                                  |
| 都度請求                | `payment_term.billing_method = 'PER_SHIPMENT'`                                                                                                                                                                                                                                               |
| 請求書の「鏡」          | `billing.invoice_header` の `previous_billed_amount`、`received_amount`、`carried_forward_amount`                                                                                                                                                                                            |
| インボイス制度          | `billing.invoice_tax_summary` の `tax_amt`                                                                                                                                                                                                                                                   |
| 軽減税率                | `sales.sales_tax_rate`。補給食カテゴリ (`NUTRITION`) の商品は `tax_category_code = 'REDUCED'`。請求では `shipment_header.ship_date` の時点の税率を適用し、返品には元の出荷日の税率を適用する。`sales_order_detail.tax_rate` は受注日の税率であり、受注の税額の見積りと受注残の与信に使用する |
| 赤伝                    | `billing.invoice_header` の `invoice_type = 'CREDIT_MEMO'`                                                                                                                                                                                                                                   |
| 振込名義による名寄せ    | `ar.customer_payer_alias`。未確認入金は `receipt.status = 'UNIDENTIFIED'`                                                                                                                                                                                                                    |
| 電子記録債権 (でんさい) | `receipt.payment_method = 'ELECTRONIC_RECORD'`                                                                                                                                                                                                                                               |
| 法人番号                | `sales.store.corporate_number`                                                                                                                                                                                                                                                               |
| 月次締め                | `finance.fiscal_period.status`                                                                                                                                                                                                                                                               |

## 採用しなかった AdventureWorks の 34 テーブル

| 分類                | テーブル                                                                                                                                                                                                               | 理由                                                                             |
| ------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------- |
| 認証 (1)            | `Person.Password`                                                                                                                                                                                                      | 認証は Keycloak が担う。データベースはパスワードを持たない                       |
| 人事 (3)            | `HumanResources.EmployeePayHistory`、`JobCandidate`、`Shift`                                                                                                                                                           | 受注から入金までの業務で使用しない。給与と応募者の個人情報を持たないためでもある |
| 在庫 (3)            | `Production.ProductInventory`、`TransactionHistory`、`TransactionHistoryArchive`                                                                                                                                       | [ロードマップ](concept.md#ロードマップ)のフェーズ 2 で扱う予定                   |
| 購買 (4)            | `Purchasing.Vendor`、`ProductVendor`、`PurchaseOrderHeader`、`PurchaseOrderDetail`                                                                                                                                     | フェーズ 3 で扱う予定                                                            |
| 生産 (4)            | `Production.BillOfMaterials`、`WorkOrder`、`WorkOrderRouting`、`ScrapReason`                                                                                                                                           | フェーズ 5 で扱う予定                                                            |
| 商品の説明資料 (10) | `Production.ProductDescription`、`ProductModelProductDescriptionCulture`、`Culture`、`ProductPhoto`、`ProductProductPhoto`、`Illustration`、`ProductModelIllustration`、`Document`、`ProductDocument`、`ProductReview` | 写真、図面、多言語の説明文などであり、受注から入金までの業務で使用しない         |
| 個人顧客 (3)        | `Sales.CreditCard`、`PersonCreditCard`、`ShoppingCartItem`                                                                                                                                                             | 企業間取引の支払は、振込とでんさいである                                         |
| 購入理由 (2)        | `Sales.SalesReason`、`SalesOrderHeaderSalesReason`                                                                                                                                                                     | 個人顧客への調査である。企業間の受注は、受注経路 (`order_channel`) で分類する    |
| 国と通貨の対応 (1)  | `Sales.CountryRegionCurrency`                                                                                                                                                                                          | 得意先と価格表がそれぞれ通貨を持つ                                               |
| 管理用 (3)          | `dbo.AWBuildVersion`、`DatabaseLog`、`ErrorLog`                                                                                                                                                                        | スキーマの版と変更履歴は Flyway、エラーは API のログが記録する                   |

後続フェーズで業務を追加する際も、同じ方針で AdventureWorks のテーブルを採用します。

## データベースで担保していない規則

外部キーと `CHECK` では表現しきれず、API が担保している規則があります。SQL で直接データを変更すると、これらは検証されません。

| 規則                                                                      | 担保する場所                                                                 |
| ------------------------------------------------------------------------- | ---------------------------------------------------------------------------- |
| 受注の請求先と納品先は、その得意先の `Billing` と `Shipping` の住所である | API (外部キーは住所の存在だけを検証する)                                     |
| 同じ商品の価格、原価、定価の有効期間は重ならない                          | API。PostgreSQL の排他制約で表現するには、拡張機能 `btree_gist` が必要である |
| 商品の現在の定価と原価は、履歴の最新の行と一致する                        | API                                                                          |
| 受注と請求書のヘッダ合計は、明細の合計と一致する                          | API (`total_due = sub_total + tax_amt` は `CHECK` で検証する)                |
| 請求書の税額は、税率別集計の合計と一致する                                | API                                                                          |
| 出荷の計上日は、締められていない会計期間に属する                          | API                                                                          |
| 与信限度額の超過時は、受注を保留にする                                    | API                                                                          |
| 受注の状態は、許可した遷移だけで変化し、変化を履歴に記録する              | API                                                                          |
| 更新のたびに、監査列を変更する                                            | API                                                                          |

一方、消込と状態履歴の追記専用、伝票の物理削除の禁止は、API が使用するロール `o2c_app` の権限で担保しています (`db/roles/01_app_roles.sql`)。

機能上の制約 (複数の受注をまとめた出荷、在庫引当、単一法人) は、[ドメインモデルの「既知の制約」](domain-model.md#既知の制約)に記載しています。
