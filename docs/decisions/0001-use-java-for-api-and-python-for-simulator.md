---
status: accepted
date: 2026-12-17
---

# API を Java、シミュレータを Python で実装する

> 2026年12月29日に、データアクセスの方法 (`JdbcClient` を使用し、JPA を使用しない) だけを [ADR-0009](0009-use-jpa-for-data-access.md) で変更しました。その他の決定は有効です。

## 背景と課題

言語に依存しない次の構成要素は、決定前に完成していました。

- DB スキーマ (Flyway 形式の SQL。PostgreSQL 16 で検証済み)
- OpenAPI 3.1 の契約
- Keycloak の realm 設定
- CDC の設定 (論理レプリケーション、Debezium)

未決定事項は、API サーバーと取引シミュレータの実装言語です。API の候補として、Java (Spring Boot) が提示されていました。

## 判断の基準

- 顧客の基幹システムを現実に近い形で再現できる
- OpenAPI の契約を先に定め、実装を契約に合わせられる
- 認証・認可、マイグレーション、トランザクションを標準的な方法で実装できる
- 想定読者であるデータエンジニアがコードを読める

## 検討した選択肢

- API は Java / Spring Boot、シミュレータは Python
- API とシミュレータの両方に Python を使用する (API は FastAPI)

## 決定

採用した選択肢: 「API は Java / Spring Boot、シミュレータは Python」。理由は次のとおりです。

- 顧客の基幹システムの再現として Java が最も現実的であり、データエンジニアが実務で接するソースに近い
- シミュレータは API のクライアントであり、言語の統一は不要である。確率分布の記述とデータ生成には Python が適する
- OpenAPI が両者の契約となり、API ファーストの原則に合致する

実装の構成は次のとおりです。

- API サーバー (`api-server/`): Java 21 / Spring Boot 4.2。OAuth2 Resource Server、`@PreAuthorize`、`JdbcClient` を使用する
- 取引シミュレータ (`simulator/`): Python 3.11 以上 / httpx。API のクライアントとしてのみ動作し、DB への書込は実施しない

### 影響

- 利点: 実際の基幹システムに近い技術構成を再現できる
- 利点: シミュレータが業務部門別のクライアントで API を実行するため、API の E2E テストを兼ねる
- 欠点: データエンジニアにとっての API コードの可読性は、Python より低下する。影響を軽減するため、JPA を使用せず SQL を直接記述し、各処理が操作するテーブルを明示する

## 選択肢の長所と短所

検討時の比較です。Spring Boot は 3、Python は 3.13 を前提に比較し、実装では Spring Boot 4.2 と Python 3.11 以上を採用しました。

### API は Java / Spring Boot、シミュレータは Python

- 利点: 国内 SIer 製の基幹システムで最も典型的な構成である
- 利点: `openapi-generator` (spring) で契約からインターフェースを生成し、実装できる
- 利点: Spring Security の OAuth2 Resource Server と、メソッド単位の `@PreAuthorize` を使用できる
- 利点: Flyway を標準で支援しており、既存の SQL をそのまま利用できる
- 利点: `@Transactional` に加え、Spring Modulith に outbox の機構がある
- 欠点: データエンジニアにとっての可読性が低い
- 欠点: API とシミュレータの言語が分かれる
- 欠点: 起動時間が長く、メモリ消費が多い (GraalVM native image で改善できる)

### API とシミュレータの両方に Python を使用する (API は FastAPI)

- 利点: データエンジニアにとっての可読性が高い
- 利点: API とシミュレータの言語を統一できる
- 中立: 中堅企業の基幹システムとしては、Java ほど典型的ではない
- 中立: 認証・認可は、Authlib などの個別のライブラリを組み合わせて実装する
- 中立: トランザクションと outbox は、SQLAlchemy で明示的に記述する
- 中立: 起動時間とメモリ消費は、Java より小さい
- 欠点: コード (Pydantic) から OpenAPI を生成する方式が標準的であり、契約を先行する開発には追加の対応が必要になる
- 欠点: Flyway は外部ツールとして実行する。Alembic を採用すると、SQL の管理が二重になる

## 補足情報

検討時には、次の点も論点に挙げました。

- 実務で接するソースシステムの主要な技術スタック (Java、.NET など)
- 想定読者 (データエンジニア) による改造の有無
- ビルド・実行環境 (コンテナのみ、またはローカルの JDK も前提とする)
