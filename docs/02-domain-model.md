# 02. ドメインモデル

## 業務フロー

```mermaid
flowchart LR
  A[受注登録<br/>DRAFT] -->|与信チェック OK| B[受注確定<br/>CONFIRMED]
  A -->|与信超過| H[与信保留<br/>CREDIT_HOLD] -->|与信管理者が解除| B
  B --> C[出荷計画<br/>shipment PLANNED]
  C --> D[出荷<br/>= 売上計上]
  D -->|締日| E[締め請求<br/>billing run]
  D -->|都度請求の得意先| E2[都度請求]
  E --> F[入金<br/>振込/でんさい]
  E2 --> F
  F --> G[消込<br/>手数料差引・端数処理]
  D -.->|返品| R[返品受入] -.-> CM[赤伝<br/>credit memo]
```

## ER 図 (主要エンティティ)

```mermaid
erDiagram
  CUSTOMER ||--o{ CUSTOMER_SITE : has
  CUSTOMER ||--o{ CUSTOMER_PAYER_ALIAS : "振込名義"
  CUSTOMER }o--|| SALES_TERRITORY : "現在の担当"
  CUSTOMER }o--|| PRICE_LIST : uses
  CUSTOMER }o--o| CUSTOMER : "親会社"
  PRICE_LIST ||--o{ PRICE_LIST_ITEM : "有効期間つき"
  PRODUCT ||--o{ PRICE_LIST_ITEM : ""
  PRODUCT }o--|| PRODUCT_SUBCATEGORY : ""
  PRODUCT_SUBCATEGORY }o--|| PRODUCT_CATEGORY : ""
  SALES_ORDER }o--|| CUSTOMER : ""
  SALES_ORDER }o--|| SALES_TERRITORY : "受注時点のスナップショット"
  SALES_ORDER ||--|{ SALES_ORDER_LINE : ""
  SALES_ORDER ||--o{ SALES_ORDER_STATUS_HISTORY : ""
  SALES_ORDER ||--o{ SHIPMENT : "分納"
  SHIPMENT ||--|{ SHIPMENT_LINE : ""
  SALES_ORDER_LINE ||--o{ SHIPMENT_LINE : ""
  SHIPMENT_LINE ||--o{ INVOICE_LINE : ""
  SHIPMENT ||--o{ SALES_RETURN : ""
  SALES_RETURN ||--|{ SALES_RETURN_LINE : ""
  SALES_RETURN_LINE ||--o{ INVOICE_LINE : "赤伝"
  INVOICE ||--|{ INVOICE_LINE : ""
  INVOICE ||--|{ INVOICE_TAX_SUMMARY : "税率ごと"
  BILLING_RUN ||--o{ INVOICE : ""
  RECEIPT ||--o{ RECEIPT_APPLICATION : ""
  INVOICE ||--o{ RECEIPT_APPLICATION : "消込 (多対多)"
```

## 状態遷移

受注 (`sales.sales_order.status`) の遷移は **DB トリガーで強制** しており、遷移はすべて `sales_order_status_history` に記録されます。API・バッチ・手作業の SQL のどこから変更しても、履歴は欠けません。

```mermaid
stateDiagram-v2
  [*] --> DRAFT
  DRAFT --> CONFIRMED
  DRAFT --> CREDIT_HOLD
  DRAFT --> CANCELLED
  CREDIT_HOLD --> CONFIRMED
  CREDIT_HOLD --> CANCELLED
  CONFIRMED --> CREDIT_HOLD
  CONFIRMED --> PARTIALLY_SHIPPED
  CONFIRMED --> SHIPPED
  CONFIRMED --> CANCELLED
  PARTIALLY_SHIPPED --> SHIPPED
  PARTIALLY_SHIPPED --> CLOSED: 残数を打ち切り
  SHIPPED --> CLOSED
```

出荷 (`fulfillment.shipment`) には状態履歴テーブルを持たせていません。代わりにマイルストーン列 (`picked_at`, `shipped_at`, `delivered_at`) を持たせています。累積スナップショットの作り方を 2 パターン (履歴テーブル型、マイルストーン列型) 比較できるようにするためです。

## 日本の商習慣の実装

| 商習慣 | 実装 |
|---|---|
| **締め請求** (月末締め翌月末払い 等) | `ref.payment_term` に締日・支払月オフセット・支払日を持たせる。`billing.billing_run` が締日ごとに得意先単位の請求書を作る |
| **都度請求** | `billing_method = 'PER_SHIPMENT'`。出荷ごとに請求書を作る |
| **請求書の「鏡」** (前回請求額・入金額・繰越額) | `billing.invoice.previous_billed_amount / received_amount / carried_forward_amount`。売掛残高の正は消込から計算する |
| **インボイス制度** (適格請求書) | 消費税は **請求書ごと・税率ごとに 1 回だけ端数処理** する (`billing.invoice_tax_summary`)。明細ごとの税額の合計とは一致しない |
| **軽減税率** | `ref.tax_rate` を有効期間つきで持つ。補給食カテゴリ (NUTRITION) が 8% |
| **振込手数料の先方負担差引** | 消込に `application_type = 'BANK_FEE'` の行を立てる。現金を伴わずに請求残を減らす |
| **赤伝の相殺** | 得意先は「請求額 − 赤伝」を 1 回で振り込む。消込で請求書に `INVOICE` (+)、赤伝に `CREDIT_MEMO` (赤伝と同じ符号の −) を立て、1 件の入金で両方を消す。入金 1 件ごとに `INVOICE + CREDIT_MEMO + ON_ACCOUNT = 入金額` が成り立つ |
| **振込名義による名寄せ** | `mdm.customer_payer_alias`。一致しない入金は `UNIDENTIFIED` (未確認入金) |
| **電子記録債権 (でんさい)** | `payment_method = 'ELECTRONIC_RECORD'` |
| **赤伝** | `invoice_type = 'CREDIT_MEMO'` で金額は負。合計すれば純売上になる |
| **法人番号** | `mdm.customer.corporate_number`。名寄せ・MDM のゴールデンキー |
| **月次締め** | `ref.fiscal_period.status`。締めた後の出荷は `posting_date` が翌期にずれる |

## 簡略化していること (既知の制約)

- 1 出荷 = 1 受注 (複数受注をまとめて出荷することはしない)
- 在庫引当なし (フェーズ 2 で追加)
- 赤伝と請求書の相殺は得意先レベルで行う (消込テーブルでは相殺しない)
- 単一法人 (`ref.company` は 1 行)
