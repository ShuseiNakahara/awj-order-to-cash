# 04. 認証・認可

「サンプルだから」と妥協せず、本番相当の構成にします。

## 認証: OIDC (Keycloak)

| クライアント | 種別 | フロー | 用途 |
|---|---|---|---|
| `o2c-api` | リソースサーバー | — | アクセストークンの `aud` |
| `o2c-web` | public | Authorization Code + **PKCE (S256)**、Device Authorization (CLI 用) | 将来の GUI / CLI |
| `sim-master`, `sim-sales-desk`, `sim-credit-desk`, `sim-warehouse`, `sim-billing`, `sim-ar`, `sim-finance` | confidential | **Client Credentials** | 取引シミュレータ。業務部門ごとに 1 つ |

- アクセストークンの有効期限は 5 分。API は JWKS で署名を検証し、`iss`, `aud`, `exp` を必ず確認する
- Implicit フローと Resource Owner Password フローは無効
- シークレットはリポジトリに置かない。realm ファイルでは `${SIM_SALES_DESK_SECRET}` のように環境変数で置き換える
- 定義: `infra/keycloak/awj-realm.json`。realm にクライアントスコープを列挙すると Keycloak 標準のスコープは作られないので、`basic` (`sub`)、`profile` (`preferred_username`)、`roles` (`realm_access.roles`) も realm ファイルで定義している

### シミュレータのクライアント

シミュレータは「何でもできる特権アカウント」を使いません。業務部門ごとに別のクライアントを持ち、それぞれのサービスアカウントに **人間と同じ業務ロール** を 1 つだけ付けます。

| クライアント | ロール | スコープ (`o2c-audience` 以外) | 担当 |
|---|---|---|---|
| `sim-master` | `o2c.admin` | `masterdata.read/write` | 商品マスタの登録・改廃 |
| `sim-sales-desk` | `sales.manager` | `masterdata.*`, `orders.*`, `orders.price_override`, `shipments.read` | 得意先登録、受注、取消、返品受付、価格改定、テリトリー再編 |
| `sim-credit-desk` | `credit.controller` | `masterdata.*`, `orders.*`, `credit.approve`, `receivables.read` | 与信限度額、与信保留の解除・却下 |
| `sim-warehouse` | `warehouse.operator` | `orders.read`, `shipments.*`, `masterdata.read` | 出荷、配達完了、返品の受領 |
| `sim-billing` | `billing.clerk` | `billing.*`, `masterdata.read` | 締め請求 |
| `sim-ar` | `ar.clerk` | `receivables.*`, `billing.read`, `masterdata.read` | 入金登録、得意先の特定、消込 |
| `sim-finance` | `finance.controller` | `finance.close`, `masterdata.*`, `receivables.read` | 為替レート、月次締め |

こうすると、シミュレータが作るデータにも職務分掌がそのまま効きます (受注を登録した `service-account-sim-sales-desk` は、その受注の与信保留を解除できない)。監査列には `service-account-sim-credit-desk` のように部門が残ります。

## 認可: スコープ × ロール × データ範囲

権限は 3 層で判定します。

1. **スコープ** (`orders.write` など): そのクライアントに何を委任したか。**OpenAPI 契約の `security` に書いたスコープを、API が起動時に契約ファイルから読み込み**、リクエスト本文を解析する前のフィルタで判定する。契約と実装でスコープがずれることはない
2. **ロール** (`sales.rep`, `credit.controller` など): その人が業務上何をしてよいか。操作単位で判定する
3. **データ範囲**: どのデータに触れてよいか。営業担当は、`mdm.sales_territory_assignment` で自分に割り当てられたテリトリー (とその配下) のデータだけを扱える

データ範囲の規則:

- 業務ロールのうち `sales.rep` しか持たない利用者だけが絞り込まれる。`sales.manager` 以上、および営業以外の業務ロール (与信、物流、経理、監査) は全テリトリーを見る
- 利用者と社員は `mdm.employee.idp_subject` (= トークンの `sub`) で結び付ける。結び付いていない営業担当は何も見えない
- 範囲外の個別リソースは 403 ではなく **404** を返す (存在の有無を漏らさない)。一覧からは黙って除かれる

実効権限は **スコープとロールの積集合** です。たとえば `o2c-web` が `credit.approve` スコープを要求できても、ユーザーに `credit.controller` ロールがなければ与信保留は解除できません。

| ロール | 主な権限 |
|---|---|
| `sales.rep` | 担当テリトリーの得意先・受注の参照と登録 |
| `sales.manager` | 配下テリトリー全体。価格の上書き (`orders.price_override`) |
| `credit.controller` | 与信限度額の変更、与信保留の解除 |
| `warehouse.operator` | 出荷の計画と実績 |
| `billing.clerk` | 締め処理、請求書 |
| `ar.clerk` | 入金登録、消込 |
| `finance.controller` | 月次締め |
| `auditor` | 全データの参照のみ |
| `o2c.admin` | 全権限 |

**職務分掌の例**: 受注を登録した人と同じ人が、その受注の与信保留を解除することはできません。API で `created_by ≠ principal` を検証します。

## 監査証跡

- API はトランザクションの先頭で `set_config('app.principal', <利用者名>, true)` (= `SET LOCAL`) を実行する。利用者名はトークンの `preferred_username` (なければ `sub`)。人が読める名前が監査列に残る
- トリガーがそれを `created_by` / `updated_by` / 状態履歴の `changed_by` に書き込む
- その結果、**CDC の全イベントに「誰が変更したか」が載る**
- outbox イベントには `principal` と `trace_id` (W3C Trace Context) が付く。API のリクエストとストリームのイベントを突き合わせられる

## DB のロール (最小権限)

| ロール | 権限 |
|---|---|
| `o2c_owner` | DDL (マイグレーション専用。アプリからは使わない) |
| `o2c_app` | DML のみ。追記のみのテーブルは UPDATE/DELETE、業務伝票は DELETE も剥奪 (`db/roles/01_app_roles.sql`) |
| `o2c_cdc` | `REPLICATION` + SELECT (`db/cdc/01_logical_replication.sql`) |
| `o2c_readonly` | 参照のみ (アドホック分析用。`db/roles/01_app_roles.sql`) |

パスワードは psql の変数や環境変数で渡し、ファイルには書きません。
