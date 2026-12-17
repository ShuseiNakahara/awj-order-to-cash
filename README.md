# AWJ Order-to-Cash — データエンジニアのための業務ソースシステム

中堅企業 (売上 800〜5,000 億円) の典型的な基幹システムのうち、**受注〜入金 (Order-to-Cash)** を本番相当の品質で再現するプロジェクトです。架空企業は「アドベンチャーワークス・ジャパン株式会社」。データエンジニアが CDC・ストリーミング・ディメンショナルモデリング・データ品質を練習するための **ソースシステム** として使います。

## 原則

- **API ファースト**: すべての機能は `api/openapi.yaml` の契約が先にあり、GUI や CLI は後から追従する
- **本番相当のセキュリティ**: OIDC (Keycloak)、スコープ × ロール × データ範囲による認可、全行に監査証跡
- **下流のモデリングに意味のある設計**: 業務キー、時間の多義性、粒度の連鎖、SCD の題材、意図的に残した DQ の論点
- **高度な取り込みに対応**: 増分抽出 API、論理レプリケーションによる CDC、transactional outbox
- **移植性**: PostgreSQL 16 のコア機能のみ使う。Lakebase / Snowflake Postgres への移行を見据える
- **ライセンスの遵守**: AdventureWorks (MIT) を流用し、出典を明記する (`NOTICE.md`)

## 現在の状態

| コンポーネント | 状態 |
|---|---|
| 設計ドキュメント (`docs/`) | ✅ |
| DB スキーマ (`db/migration/`, Flyway 形式) | ✅ PostgreSQL 16 で検証済み |
| CDC 設定 (`db/cdc/`, `infra/debezium/`) | ✅ 論理デコーディングは確認済み。Debezium は未実行 |
| OpenAPI 契約 (`api/openapi.yaml`) | ✅ OpenAPI 3.1 の仕様検証を通過。全レスポンスを結合テストでスキーマ検証 |
| API サーバー (`api-server/`, Java 21 / Spring Boot) | ✅ 結合テスト 11 件 (業務フロー、セキュリティ、契約) |
| Keycloak の realm (`infra/keycloak/`) | ✅ Keycloak 26 で起動し、シミュレータのトークンで検証済み |
| 取引シミュレータ (`simulator/`, Python) | ✅ ローカルの PostgreSQL + Keycloak + API で 20 か月分を生成して検証済み |
| docker-compose | ⚠️ 構文と初期化 SQL のみ検証。Docker では未起動 |

## ドキュメント

1. [コンセプトとドメイン選定](docs/01-concept.md)
2. [ドメインモデル (業務フロー、ER、状態遷移、日本の商習慣)](docs/02-domain-model.md)
3. [下流のデータエンジニアリングを見据えた設計](docs/03-data-engineering.md)
4. [認証・認可](docs/04-security.md)
5. [プラットフォーム互換性](docs/05-platform-compatibility.md)
6. [取引シミュレータ](docs/06-simulator.md)

## クイックスタート

### スタック全体 (Docker)

```bash
cp .env.example .env
```

`.env` のパスワードとシークレットをすべて書き換えてから起動します。

```bash
docker compose up -d
```

```bash
./infra/debezium/register.sh
```

取引シミュレータを起動します。初回は `SIM_START` の日付で初期設定を行い、昨日まで過去分を生成してから、実時間で取引を発生させ続けます。

```bash
docker compose --profile sim up -d simulator
```

### DB だけを検証する (ローカルの PostgreSQL 16, wal_level=logical)

```bash
createdb o2c_test
```

```bash
PGDATABASE=o2c_test ./scripts/test-db.sh
```

### API の結合テスト (ローカルの PostgreSQL 16 が必要)

テストは `o2c_it` データベースを作り直して使います。接続先は環境変数 `O2C_TEST_PG` (管理用 DB への JDBC URL。既定は `jdbc:postgresql://localhost:54329/postgres?user=postgres`) で変えられます。

```bash
cd api-server && mvn test
```

### Docker を使わずに全体を動かす

[docs/06-simulator.md の「ローカルでの実行」](docs/06-simulator.md#ローカルでの実行) を参照してください。

## 構成

```
api/openapi.yaml            API 契約 (正)
db/migration/V*.sql         スキーマ (Flyway)
db/cdc/                     パブリケーションと CDC 用ロール (環境ごとに別管理)
db/roles/                   アプリ用・参照用の DB ロール (最小権限)
db/seed/bootstrap_org.sql   組織マスタ (テリトリー、社員、倉庫、価格表、商品分類)。本番相当の初期データ
db/seed/dev_sample.sql      開発用の最小サンプル (商品・得意先 数件)
db/tests/smoke_o2c.sql      受注〜消込の E2E と、制約の否定テスト
api-server/                 API サーバー (Java 21 / Spring Boot)
simulator/                  取引シミュレータ (Python)
infra/keycloak/             realm 定義
infra/debezium/             CDC コネクタ / outbox コネクタ
docs/                       設計書と ADR
```

## ライセンス

[MIT License](LICENSE)。AdventureWorks (MIT) から流用した部分と出典は [NOTICE.md](NOTICE.md) に記載しています。
