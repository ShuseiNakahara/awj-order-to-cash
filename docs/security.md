# 認証・認可

本システムは、シミュレータを含む全クライアントに、本番環境と同等の認証・認可を適用します。単一の管理者トークンでもデータ生成は可能ですが、その場合は監査列の値が一律になり、受注登録者による与信保留の解除など、実務では禁止される操作も記録されます。権限と監査を含む現実的なデータを生成するため、部門別の権限を適用しています。

## リクエストの検証手順

与信部門のクライアントが保留中の受注を解除する場合を例とします。

```text
POST /api/v1/sales-orders/SO-202612-000123:release-credit-hold
Authorization: Bearer <sim-credit-desk のトークン>
If-Match: "3"
```

API は次の順序で検証します。

| 順序 | 検証項目 | 検証内容 | 失敗時の応答 |
| --- | --- | --- | --- |
| 1 | トークン | 署名、発行者 (`iss`)、対象者 (`aud` = `o2c-api`)、有効期限 (`exp`) | 401 |
| 2 | スコープ | クライアントに `credit.approve` が許可されている | 403 |
| 3 | ロール | 利用者が `credit.controller` を保持している | 403 |
| 4 | データ範囲 | 受注が閲覧可能なテリトリーに属する | 404 |
| 5 | 競合 | `If-Match` の値が現在の `row_version` と一致する | 412 |
| 6 | 職務分掌 | 受注の登録者と解除者が異なる | 403 |

## 認証: OIDC (Keycloak)

| クライアント | 種別 | フロー | 用途 |
| --- | --- | --- | --- |
| `o2c-api` | リソースサーバー | — | アクセストークンの `aud` |
| `sim-*` (7 種類) | confidential | **Client Credentials** | 取引シミュレータ。業務部門ごとに 1 つ |

- アクセストークンの有効期限は 5 分とする
- Implicit フローと Resource Owner Password フローは使用しない
- シークレットはリポジトリに格納しない。`infra/keycloak/awj-realm.json` では `${SIM_SALES_DESK_SECRET}` 形式で環境変数を参照する

realm の登録済み利用者は、シミュレータのサービスアカウントのみです。GUI の実装時には、人間の利用者の登録が必要です。

realm ファイルでクライアントスコープを定義した場合、Keycloak は標準スコープを自動生成しません。このため、`basic` (`sub`)、`profile` (`preferred_username`)、`roles` (`realm_access.roles`) を同一ファイルで定義しています。これらを削除すると、トークンから利用者名とロールが欠落します。

### シミュレータのクライアント

シミュレータは部門別のクライアントを使用します。各サービスアカウントには、人間の利用者と共通の業務ロールを 1 つ付与しています。

| クライアント | ロール | スコープ (`o2c-audience` 以外) | 担当業務 |
| --- | --- | --- | --- |
| `sim-product-desk` | `o2c.admin` | `products.*`, `organization.read` | 商品の登録・改廃、定価と標準原価の変更 |
| `sim-sales-desk` | `sales.manager` | `customers.*`, `products.*`, `organization.*`, `orders.*`, `orders.price_override`, `shipments.read` | 得意先登録、受注、取消、返品受付、価格改定、特売、テリトリー再編 |
| `sim-credit-desk` | `credit.controller` | `customers.*`, `orders.*`, `credit.approve`, `receivables.read` | 与信限度額の変更、与信保留の解除・却下 |
| `sim-warehouse` | `warehouse.operator` | `products.read`, `orders.read`, `shipments.*` | 出荷、配達完了、返品の受領 |
| `sim-billing` | `billing.clerk` | `billing.*` | 締め請求 |
| `sim-ar` | `ar.clerk` | `customers.read`, `billing.read`, `receivables.*` | 入金登録、得意先の特定、消込 |
| `sim-finance` | `finance.controller` | `currency-rates.*`, `finance.read`, `finance.close`, `receivables.read` | 為替レート、月次締め |

`orders.*` などの表記は、`.read` と `.write` の両方を示します。`billing.*` は `billing.read` と `billing.run` を示します。

`sim-product-desk` のロールは `o2c.admin` ですが、スコープは商品の登録・変更と組織の参照に限定しています。そのため、受注と入金の操作は不可能です。

### 参照と設定のスコープ

得意先、商品、組織、為替レートは管理する部門が異なるため、スコープを分けています。

| スコープ | 対象 |
| --- | --- |
| `customers.*` | 得意先 (住所と担当者を含む) |
| `products.*` | 商品、価格表、特売、物流センター、運送方法 |
| `organization.*` | 社員、テリトリー、都道府県とテリトリーの対応 |
| `currency-rates.*` | 為替レート |
| `finance.read`、`finance.close` | 会計期間の参照、月次締め |

## 認可: スコープ × ロール × データ範囲

権限は次の 3 層で判定します。

1. **スコープ**: アプリケーションに委任した権限 (`orders.write` など)
2. **ロール**: 利用者の業務上の権限 (`credit.controller` など)
3. **データ範囲**: 操作対象として許可する行

実効権限はスコープとロールの積集合です。将来の GUI が `credit.approve` スコープを要求した場合でも、利用者が `credit.controller` ロールを保持していなければ、与信保留は解除できません。`credit.controller` を保持する利用者も、参照用スコープのみのアプリケーションからは解除できません。

API は起動時に OpenAPI 契約の `security` を読み込み、スコープの判定に使用します。契約の変更は次回起動時に反映されます。

### ロール

| ロール | 主要な権限 |
| --- | --- |
| `sales.rep` | 担当テリトリーに属する得意先の参照、受注の参照・登録・確定・取消、返品の受付 |
| `sales.manager` | 全テリトリーに対する `sales.rep` の操作、得意先の登録、価格改定、特売の登録、都道府県のテリトリーの変更、価格の上書き (`orders.price_override` スコープも必要) |
| `credit.controller` | 与信限度額の変更、与信保留の解除、受注の取消 |
| `warehouse.operator` | 出荷の計画と実績登録、返品の受領 |
| `billing.clerk` | 締め処理 |
| `ar.clerk` | 入金登録、得意先の特定、消込 |
| `finance.controller` | 為替レートの登録、月次締め |
| `auditor` | 全データの参照のみ |
| `o2c.admin` | ほぼ全操作のロール検証を通過する。実行可能な操作はスコープに依存する |

### データ範囲

制限の対象は、業務ロールとして `sales.rep` のみを保持する利用者です。`sales.manager` と、営業以外の業務ロール (与信、物流、請求、売掛、経理、監査) は全テリトリーを参照できます。

- 利用者と社員は、`human_resources.employee.login_id` とトークンの `sub` により関連付ける。未関連の営業担当者は、全データを参照できない
- 担当テリトリーは、営業担当者の現在のテリトリー (`sales.sales_person.territory_id`) とする。退職者 (`current_flag = false`) は、全データを参照できない
- 範囲外の個別リソースには、403 ではなく **404** を返却する。403 の返却はリソースの存在を開示するためである。一覧では範囲外の行を除外する

判定に使用するテリトリーは、リソースごとに異なります。受注と出荷は受注時点、得意先、返品、請求書、入金は得意先の現在のテリトリーを使用します。再編後の新しい担当者は、継承した得意先を参照できますが、再編前の受注は参照できません。

初期データの社員には `login_id` が未設定です。`sales.rep` の制限を検証するには、Keycloak に利用者を登録し、その `sub` を社員に設定してください。結合テスト (`SecurityIT`) に設定例が存在します。

### 職務分掌

受注の登録者は、当該受注の与信保留を解除できません。ロールのみでは制御できない条件であるため、API が登録者 (`created_by`) と実行者を比較します。シミュレータでは、`sim-sales-desk` が受注を登録し、`sim-credit-desk` が保留を解除します。

## 監査証跡

- API はトランザクションの開始時に、利用者名を設定変数 `app.principal` に格納する。利用者名はトークンの `preferred_username` (存在しない場合は `sub`) とする
- トリガーが `app.principal` の値を `created_by`、`updated_by`、状態履歴の `changed_by` に記録する。値が未設定の場合は DB の接続ユーザー名を記録するため、SQL による直接操作を識別できる
- outbox のイベントは利用者名と `trace_id` (W3C Trace Context) を含み、API のリクエストと照合できる

CDC の登録・更新イベントは、行の一部として変更者を含みます。削除イベントは削除者を含みません。行に残存する `updated_by` は、最終更新者を示します。

## DB ロール

API の検証に不具合が存在する場合でも不正な変更を防止できるように、DB ロールの権限を分離しています。

| ロール | 権限 |
| --- | --- |
| `o2c_owner` | スキーマの変更。マイグレーション専用であり、アプリケーションでは使用しない |
| `o2c_app` | データの参照と更新。消込と状態履歴の更新・削除、業務伝票の削除は禁止 (`db/roles/01_app_roles.sql`) |
| `o2c_cdc` | レプリケーションと参照 (`db/cdc/01_logical_replication.sql`) |
| `o2c_readonly` | 参照のみ。outbox は対象外 (`db/roles/01_app_roles.sql`) |

パスワードは psql の変数または環境変数で指定し、ファイルには記載しません。
