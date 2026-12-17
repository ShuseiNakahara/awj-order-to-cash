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
| 開発用マスタデータとスモークテスト | ✅ 受注から消込まで通過 |
| OpenAPI 契約 (`api/openapi.yaml`) | ✅ OpenAPI 3.1 の仕様検証を通過 |
| Keycloak の realm (`infra/keycloak/`) | ✅ 定義のみ。未起動 |
| docker-compose | ⚠️ 構文チェックのみ。未起動 |
| API の実装 | ⏸ 言語を議論中 (`docs/adr/0001-implementation-language.md`) |
| 取引シミュレータ | ⏸ 設計のみ (`docs/06-simulator.md`) |

## ドキュメント

1. [コンセプトとドメイン選定](docs/01-concept.md)
2. [ドメインモデル (業務フロー、ER、状態遷移、日本の商習慣)](docs/02-domain-model.md)
3. [下流のデータエンジニアリングを見据えた設計](docs/03-data-engineering.md)
4. [認証・認可](docs/04-security.md)
5. [プラットフォーム互換性](docs/05-platform-compatibility.md)
6. [取引シミュレータ](docs/06-simulator.md)

## クイックスタート

### DB だけを検証する (ローカルの PostgreSQL 16, wal_level=logical)

```bash
createdb o2c_test
```

```bash
PGDATABASE=o2c_test ./scripts/test-db.sh
```

### スタック全体 (Docker)

```bash
cp .env.example .env
```

```bash
docker compose up -d
```

```bash
./infra/debezium/register.sh
```

## 構成

```
api/openapi.yaml            API 契約 (正)
db/migration/V*.sql         スキーマ (Flyway)
db/cdc/                     パブリケーションと CDC 用ロール (環境ごとに別管理)
db/seed/dev_master.sql      開発用の最小マスタ
db/tests/smoke_o2c.sql      受注〜消込の E2E と、制約の否定テスト
infra/keycloak/             realm 定義
infra/debezium/             CDC コネクタ / outbox コネクタ
docs/                       設計書と ADR
```
