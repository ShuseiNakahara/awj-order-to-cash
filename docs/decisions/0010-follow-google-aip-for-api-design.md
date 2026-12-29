---
status: accepted
date: 2026-12-29
---

# API の設計を Google の AIP に合わせる

## 背景と課題

API の契約 (`api/openapi.yaml`) は、特定の設計指針を定めずに作成しました。状態遷移の `POST /sales-orders/{番号}:confirm` は、Google の API 設計指針である [AIP](https://google.aip.dev/) (API Improvement Proposals) と同じ形です。一方で、一覧の `updatedSince` や `cursor` のように、独自に決めた名前と規則もあります。

この状態には、次の 2 つの問題があります。

- 契約のどの部分が標準に基づき、どの部分が独自の規則であるかを、読者が判断できない
- 操作を追加するたびに、名前や形式を個別に決める必要がある

API の設計を、どの指針に合わせるべきでしょうか。

## 判断の基準

- 独自の規則と実装をできる限り減らす
- 公開されている原典を読めば、契約の意図を理解できる
- 受注から入金までの業務と、行単位の参照範囲を表現できる
- curl などの一般的な HTTP のツールで操作できる

リポジトリは開発中であるため、後方互換性は基準に含めていません。

## 検討した選択肢

- 現在の契約を維持する
- AIP に完全に準拠する
- AIP に合わせ、例外の理由を限定する
- OData、GraphQL、gRPC のいずれかで書き直す

## 決定

採用した選択肢: 「AIP に合わせ、例外の理由を限定する」。4 つの基準をすべて満たすためです。

HTTP と JSON を使用する REST の形式と、OpenAPI による契約は維持します。AIP の規定は Protocol Buffers を例に書かれているため、[AIP-127](https://google.aip.dev/127) に従って HTTP と JSON の形式に読み替えます。AIP は改訂されるため、2026年11月20日時点の [`b78e92a`](https://github.com/aip-dev/google.aip.dev/tree/b78e92a9bfdaa03013e32325ba84068ebc570cd8/aip/general) を基準とします。

AIP と異なる設計にするのは、次のいずれかの理由がある場合に限ります。

- 同じ目的の仕様を IETF が定めている (策定中のものを含む)
- 業務の要件である

### AIP に合わせて変更する項目

| 項目             | 現在                                      | 変更後                                                                                    | 根拠                                                                                          |
| ---------------- | ----------------------------------------- | ----------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| パス             | `/sales-orders`                           | `/salesOrders`                                                                            | [AIP-122](https://google.aip.dev/122)                                                         |
| リソースの識別   | `salesOrderNumber: "SO-..."`              | `name: "salesOrders/SO-..."`。他のリソースも `customer: "customers/..."` のように参照する | [AIP-122](https://google.aip.dev/122)                                                         |
| 状態を変える操作 | `:release-credit-hold`                    | `:releaseCreditHold`                                                                      | [AIP-136](https://google.aip.dev/136)                                                         |
| 状態             | `status`                                  | `state`                                                                                   | [AIP-216](https://google.aip.dev/216)                                                         |
| 日時             | `createdAt`、`updatedAt`                  | `createTime`、`updateTime`                                                                | [AIP-148](https://google.aip.dev/148)                                                         |
| 一覧の応答       | `items`                                   | `salesOrders` のような、リソース名の複数形                                                | [AIP-132](https://google.aip.dev/132)                                                         |
| ページの分割     | `limit`、`cursor`、`nextCursor`           | `pageSize`、`pageToken`、`nextPageToken`                                                  | [AIP-158](https://google.aip.dev/158)                                                         |
| 一覧の絞り込み   | `updatedSince`、`status` などの個別の引数 | `filter=updateTime >= "..." AND state = "CONFIRMED"`                                      | [AIP-160](https://google.aip.dev/160)                                                         |
| 金額             | 文字列 `"1234.5"`                         | `google.type.Money` (`currencyCode`、`units`、`nanos`)                                    | [AIP-143](https://google.aip.dev/143)                                                         |
| 数量と為替レート | 文字列 `"1.5"`                            | `google.type.Decimal` (`{"value": "1.5"}`)                                                | [google.type](https://github.com/googleapis/googleapis/blob/master/google/type/decimal.proto) |
| 為替レートの更新 | `PUT /currency-rates`                     | `POST /currencyRates:batchUpdate`                                                         | [AIP-127](https://google.aip.dev/127)、[AIP-234](https://google.aip.dev/234)                  |

`filter` で使用できる項目と演算子は、一覧ごとに契約で限定します。索引のない検索を防ぎ、構文解析の実装を小さくするためです。

### AIP と異なる設計にする項目

| 項目                         | AIP                                                                  | 採用する設計                                                                                                                                                  | 理由        |
| ---------------------------- | -------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------- |
| エラー                       | `google.rpc.Status` ([AIP-193](https://google.aip.dev/193))          | `application/problem+json` ([RFC 9457](https://www.rfc-editor.org/rfc/rfc9457))。ステータスコードは [RFC 9110](https://www.rfc-editor.org/rfc/rfc9110) に従う | IETF の仕様 |
| 同時更新の検出               | `etag` フィールド、409 ([AIP-154](https://google.aip.dev/154))       | `ETag` と `If-Match` ヘッダー、412 (RFC 9110)。`If-Match` がない場合は 428 ([RFC 6585](https://www.rfc-editor.org/rfc/rfc6585))                               | IETF の仕様 |
| 部分更新                     | `update_mask` ([AIP-134](https://google.aip.dev/134))                | JSON Merge Patch ([RFC 7396](https://www.rfc-editor.org/rfc/rfc7396))                                                                                         | IETF の仕様 |
| 再送の識別                   | `request_id` ([AIP-155](https://google.aip.dev/155))                 | `Idempotency-Key` ヘッダー ([IETF の草案](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/))                                       | IETF の仕様 |
| 業務日付                     | `google.type.Date` ([AIP-142](https://google.aip.dev/142))           | `2027-01-23` 形式の文字列 ([RFC 3339](https://www.rfc-editor.org/rfc/rfc3339))                                                                                | IETF の仕様 |
| 参照できないリソースへの応答 | 403 ([AIP-211](https://google.aip.dev/211))                          | 存在しない場合と同じ 404 (RFC 9110)                                                                                                                           | IETF の仕様 |
| 一覧の参照範囲               | 利用者によって結果を変えない ([AIP-132](https://google.aip.dev/132)) | ロール `sales.rep` の利用者には、担当テリトリーの行だけを返す                                                                                                 | 業務の要件  |
| リソース ID の文字           | 小文字 ([AIP-122](https://google.aip.dev/122))                       | `SO-202701-000123` のような、伝票に記載する番号をそのまま使用する                                                                                             | 業務の要件  |
| 基準日の指定                 | 規定なし                                                             | 価格と未消込の請求書の一覧で `asOf` を受け付ける                                                                                                              | 業務の要件  |
| 消込の取消                   | 規定なし                                                             | 消込を削除せず、取消の対象を指定した消込を追加する                                                                                                            | 業務の要件  |

どちらの表にもない項目は AIP に従います。新しい例外が必要になった場合は、2 つの理由のどちらに当たるかを契約の説明に記載します。どちらにも当たらない場合は、この ADR を置き換える新しい ADR を作成します。

### 増分抽出の保証を契約から除く

現在の契約は、一覧が (`updatedAt`, キー) の順に並び、カーソルがページをまたいでも安定することを保証しています。この保証は AIP になく、どちらの例外の理由にも当たらないため、廃止します。並び順は契約に含めず、`pageToken` の内容にも依存しないよう利用者に求めます。

廃止後も、`filter` に `updateTime` を指定した抽出は可能です。取得中に更新された行の重複や欠落には、取り込む側が対処します。具体的には、基準時刻を数分戻して取得し、リソース名で重複を排除します。

業務システムからの抽出では、取り込む側にこのような対処を求められる場合があります。たとえば Microsoft は、Dynamics 365 の財務と運用のデータを増分で連携する際に[同じレコードが重複しうる](https://learn.microsoft.com/power-apps/maker/data-platform/azure-synapse-link-select-fno-data#access-incremental-data-changes-from-finance-and-operations)とし、下流での対処を求めています。保証を除くことで、データエンジニアは同様の課題を本リポジトリで練習できます。

### 影響

- 利点: 名前と形式を、AIP と IETF の仕様から決められる
- 利点: 独自の規則を、業務の要件に限定できる
- 利点: 金額に通貨コードを付けるため、金額だけを取り出しても通貨を判別できる
- 欠点: 契約、API サーバー、結合テスト、シミュレータ、文書を、互換性のない形で変更する必要がある
- 欠点: `filter` の構文解析を実装する必要がある
- 欠点: 金額を整数部と小数部に分けて表すため、読み書きに変換が必要になる
- 欠点: AIP の標準のエラー形式を前提とするツールやライブラリは、そのままでは使用できない
- 欠点: `Idempotency-Key` は草案であり、RFC になるまでに仕様を変更される可能性がある

### 確認方法

契約と実装の一致は、引き続き `ContractIT` で検証します。AIP への準拠を自動で検査する仕組みはありません。Google の [API Linter](https://linter.aip.dev/) は Protocol Buffers の定義を対象とし、OpenAPI を検査できないためです。契約を変更するときは、対応する AIP をレビューで確認します。

## 選択肢の長所と短所

### 現在の契約を維持する

- 利点: 変更作業が発生しない
- 欠点: 「背景と課題」に挙げた 2 つの問題が残る

### AIP に完全に準拠する

- 利点: 原典との差分を管理せずに済む
- 欠点: エラーと同時更新の検出に、HTTP の標準仕様ではなく Google の形式を使用することになる
- 欠点: 担当テリトリーによる参照範囲の制限が、AIP-132 の推奨に反する

### AIP に合わせ、例外の理由を限定する

- 利点: HTTP の標準仕様と業務の要件を維持しながら、独自の規則を減らせる
- 中立: 原典と異なる箇所は残るが、理由が 2 つに限られ、文書で確認できる
- 欠点: 読者は、AIP に加えて例外の一覧も確認する必要がある

### OData、GraphQL、gRPC のいずれかで書き直す

- 利点: OData と GraphQL では、取得する項目と条件を利用者が指定できる
- 利点: gRPC では、型の付いたクライアントを生成できる
- 欠点: 業務の規則、認可、状態遷移の実装は減らない
- 欠点: OData と GraphQL では、関連するデータをたどる経路ごとに、スコープと行の参照範囲を検査する必要がある
- 欠点: OData の Java 実装である Apache Olingo は、2025年12月に[引退した](https://attic.apache.org/projects/olingo.html)
- 欠点: gRPC は、curl などの一般的な HTTP のツールでは操作しにくい

## 補足情報

この ADR は方針だけを定めます。契約と実装は別の変更で移行し、それまでは現在の契約が有効です。

[ADR-0009](0009-use-jpa-for-data-access.md) で別途検討するとしていた OData は、この決定により採用しません。

`Idempotency-Key` の草案が廃止された場合は、AIP-155 の `request_id` への変更を検討します。

- [AIP-200](https://google.aip.dev/200): AIP と異なる設計にする場合の、理由の記録方法
