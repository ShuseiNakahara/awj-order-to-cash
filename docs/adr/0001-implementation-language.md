# ADR 0001: API の実装言語

- 状態: **採択** — API は Java 21 / Spring Boot、シミュレータは Python
- 日付: 2026-12-17

## 決定

**分離案** を採ります。

- **API サーバー** (`api-server/`): Java 21 / Spring Boot 4.2。OAuth2 Resource Server、`@PreAuthorize`、`JdbcClient` (JPA は使わない。SQL をそのまま読めるようにするため)
- **取引シミュレータ** (`simulator/`): Python 3.11 以上 / httpx。API のクライアントとしてのみ動き、DB には書き込まない

両者のあいだにあるのは OpenAPI の契約だけです。シミュレータが API を業務部門ごとのクライアントで呼ぶので、シミュレータ自体が API の E2E テストになります。

以下は、決定前の比較 (記録として残す)。

## 背景

言語に依存しない層は、先に完成させました。

- DB スキーマ (Flyway 形式の SQL。PostgreSQL 16 で検証済み)
- OpenAPI 3.1 の契約
- Keycloak の realm 設定
- CDC の設定 (論理レプリケーション、Debezium)

残っているのは、API サーバーとシミュレータの実装言語の決定です。候補に Java (Spring Boot) が挙がっています。

## 選択肢の比較

| 観点 | Java 21 / Spring Boot 3 | Python 3.13 / FastAPI |
|---|---|---|
| 「Mid-Market の基幹システムらしさ」 | ◎ 国内 SIer 製の基幹システムで最も典型的 | ○ |
| OpenAPI ファースト | ◎ `openapi-generator` (spring) でインターフェースを生成し、実装する | ○ コード (Pydantic) から OpenAPI を生成する流れが自然。契約が先の開発にはひと工夫いる |
| 認証・認可 | ◎ Spring Security の OAuth2 Resource Server。メソッド単位の `@PreAuthorize` | ○ 自前で組み合わせる (Authlib など) |
| マイグレーション | ◎ Flyway を標準でサポート。今の SQL がそのまま使える | ○ Flyway を外部ツールとして実行する (Alembic にすると SQL の二重管理になる) |
| トランザクション、outbox | ◎ `@Transactional`。Spring Modulith に outbox の仕組みがある | ○ SQLAlchemy で明示的に書く |
| データエンジニアが読めるか | △ | ◎ |
| シミュレータとの言語統一 | △ シミュレータは Python のほうが向いている | ◎ |
| 起動の速さ、メモリ | △ (GraalVM native image で改善できる) | ○ |

## 推奨案 (たたき台)

**API は Java / Spring Boot、シミュレータは Python** とする分離案を推します。

- 「顧客の基幹システム」の写像としては Java が最も現実的。データエンジニアが現場で接するソースに近い
- シミュレータは API のクライアントにすぎないので、言語を揃える必要はない。確率分布の記述やデータ生成は Python が圧倒的に書きやすい
- OpenAPI が両者の契約になる。これは API ファーストという原則そのもの

## 議論したい点

1. 現場でよく接するソースシステムの技術スタック (Java が主流か、.NET も多いか)
2. 想定読者 (データエンジニア) がこのソースを改造することを想定するか
3. ビルド・実行環境 (コンテナのみか、ローカルの JDK も前提にするか)
