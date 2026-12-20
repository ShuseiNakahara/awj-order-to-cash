# ADR 0001: API の実装言語

- 状態: **採択** — API は Java 21 / Spring Boot、シミュレータは Python
- 日付: 2026年12月17日

## 決定

API とシミュレータの実装言語を分離します。

- **API サーバー** (`api-server/`): Java 21 / Spring Boot 4.2。OAuth2 Resource Server、`@PreAuthorize`、`JdbcClient` を使用する
- **取引シミュレータ** (`simulator/`): Python 3.11 以上 / httpx。API のクライアントとしてのみ動作し、DB への書込は実施しない

両者は OpenAPI の契約のみを共有します。シミュレータは業務部門別のクライアントで API を実行するため、API の E2E テストを兼ねます。

## 影響

Java の採用により、実際の基幹システムに近い技術構成を再現できます。一方、データエンジニアにとっての API コードの可読性は、Python より低下します。この影響を軽減するため、JPA を使用せず SQL を直接記述し、各処理が操作するテーブルを明示しています。

## 決定前の比較

以下は決定時点の検討記録です。比較表の「Spring Boot 3」は検討時点の記載であり、実装では 4.2 を採用しました。

### 背景

言語に依存しない次の構成要素は、決定前に完成していました。

- DB スキーマ (Flyway 形式の SQL。PostgreSQL 16 で検証済み)
- OpenAPI 3.1 の契約
- Keycloak の realm 設定
- CDC の設定 (論理レプリケーション、Debezium)

未決定事項は API サーバーとシミュレータの実装言語であり、候補として Java (Spring Boot) が提示されていました。

### 選択肢

| 観点 | Java 21 / Spring Boot 3 | Python 3.13 / FastAPI |
| --- | --- | --- |
| 中堅企業の基幹システムとしての典型性 | ◎ 国内 SIer 製の基幹システムで最も典型的 | ○ |
| OpenAPI ファースト | ◎ `openapi-generator` (spring) でインターフェースを生成し、実装する | ○ コード (Pydantic) から OpenAPI を生成する方式が標準的。契約を先行する開発には追加の対応が必要 |
| 認証・認可 | ◎ Spring Security の OAuth2 Resource Server。メソッド単位の `@PreAuthorize` | ○ 個別のライブラリを組み合わせて実装する (Authlib など) |
| マイグレーション | ◎ Flyway を標準で支援。既存の SQL をそのまま利用可能 | ○ Flyway を外部ツールとして実行する (Alembic の採用時は SQL の二重管理が発生) |
| トランザクション、outbox | ◎ `@Transactional`。Spring Modulith に outbox の機構が存在 | ○ SQLAlchemy で明示的に記述する |
| データエンジニアにとっての可読性 | △ | ◎ |
| シミュレータとの言語統一 | △ シミュレータには Python が適する | ◎ |
| 起動時間、メモリ消費 | △ (GraalVM native image で改善可能) | ○ |

### 推奨案

**API は Java / Spring Boot、シミュレータは Python** とする分離案を推奨しました。理由は次のとおりです。

- 顧客の基幹システムの再現として Java が最も現実的であり、データエンジニアが実務で接するソースに近い
- シミュレータは API のクライアントであり、言語の統一は不要である。確率分布の記述とデータ生成には Python が適する
- OpenAPI が両者の契約となり、API ファーストの原則に合致する

### 検討時の論点

1. 実務で接するソースシステムの主要な技術スタック (Java、.NET など)
2. 想定読者 (データエンジニア) による改造の有無
3. ビルド・実行環境 (コンテナのみ、またはローカルの JDK も前提とする)
