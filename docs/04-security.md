# 04. 認証・認可

「サンプルだから」と妥協せず、本番相当の構成にします。

## 認証: OIDC (Keycloak)

| クライアント | 種別 | フロー | 用途 |
|---|---|---|---|
| `o2c-api` | リソースサーバー | — | アクセストークンの `aud` |
| `o2c-web` | public | Authorization Code + **PKCE (S256)**、Device Authorization (CLI 用) | 将来の GUI / CLI |
| `o2c-simulator` | confidential | **Client Credentials** | 取引シミュレータ |

- アクセストークンの有効期限は 5 分。API は JWKS で署名を検証し、`iss`, `aud`, `exp` を必ず確認する
- Implicit フローと Resource Owner Password フローは無効
- シークレットはリポジトリに置かない。realm ファイルでは `${SIMULATOR_CLIENT_SECRET}` のように環境変数で置き換える
- 定義: `infra/keycloak/awj-realm.json`

## 認可: スコープ × ロール × データ範囲

権限は 3 層で判定します。

1. **スコープ** (`orders.write` など): そのクライアントに何を委任したか。エンドポイントの入口で判定する
2. **ロール** (`sales.rep`, `credit.controller` など): その人が業務上何をしてよいか。操作単位で判定する
3. **データ範囲**: どのデータに触れてよいか。営業担当は、`mdm.sales_territory_assignment` で自分に割り当てられたテリトリー (とその配下) のデータだけを扱える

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
| `simulator` | シミュレータ専用。人間には付与しない |

**職務分掌の例**: 受注を登録した人と同じ人が、その受注の与信保留を解除することはできません。API で `created_by ≠ principal` を検証します。

## 監査証跡

- API はトランザクションの先頭で `SET LOCAL app.principal = '<sub>'` を実行する
- トリガーがそれを `created_by` / `updated_by` / 状態履歴の `changed_by` に書き込む
- その結果、**CDC の全イベントに「誰が変更したか」が載る**
- outbox イベントには `principal` と `trace_id` (W3C Trace Context) が付く。API のリクエストとストリームのイベントを突き合わせられる

## DB のロール (最小権限)

| ロール | 権限 |
|---|---|
| `o2c_owner` | DDL (マイグレーション専用。アプリからは使わない) |
| `o2c_app` | DML のみ (実装時に作る) |
| `o2c_cdc` | `REPLICATION` + SELECT (`db/cdc/01_logical_replication.sql`) |
| `o2c_readonly` | 参照のみ (アドホック分析用。実装時に作る) |

パスワードは psql の変数や環境変数で渡し、ファイルには書きません。
