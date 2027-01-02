# AWJ Order-to-Cash — 受注から入金までを再現する業務システム

公開サンプルデータの多くは、過度に整理されています。受注と売上は 1 対 1 で対応し、入金額は請求額と一致し、得意先の担当部署は過去の時点でも現在の値で記録されています。

実際の基幹システムでは、1 件の受注が複数回に分割して出荷され、他の受注と合算して月末に請求され、翌月に振込手数料を控除した金額で入金されます。「12月の売上」の集計を依頼されても、どの時点の、どの金額を採用するかによって結果は変動します。しかし、企業の業務データは通常公開されないため、この複雑さを手元で試す機会は限られます。

そこで、データだけでなく、データを生み出す業務システムごと用意しました。本リポジトリは、**データエンジニアの、データエンジニアによる、データエンジニアのための業務システム** です。中堅企業 (売上 800〜5,000 億円) の基幹システムのうち、受注〜入金 (Order-to-Cash) を実行可能な形で再現します。

舞台は、自転車の製造卸を営む架空の企業「アドベンチャーワークス・ジャパン株式会社」です。Microsoft のサンプル企業 AdventureWorks の日本法人という設定であり、英語名 AdventureWorks Japan を略して **AWJ** と呼びます。リポジトリ名の `awj` は、この略称に由来します。

AWJ のデータベース、API、認証基盤に加え、取引を継続的に生成するシミュレータを収録しています。CDC、ストリーミング、ディメンショナルモデリング、データ品質テストのデータソースとして利用できます。

## 文書一覧と推奨順序

全文書の通読は不要です。最初に [ドメインモデル](docs/domain-model.md) を参照してください。受注 1 件を入金まで追跡し、締め請求や消込などの用語を定義しています。他の文書は、この業務フローの理解を前提とします。

| 目的                                         | 推奨順序                                                                                                    |
| -------------------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| テーブルの関係 (ER 図) の確認                | [ドメインモデル](docs/domain-model.md) → [論理データモデル](docs/logical-data-model.md)                     |
| テーブル定義と AdventureWorks との差分の確認 | ドメインモデル → [データベース設計](docs/database-design.md)                                                |
| データモデルの設計、SQL による分析           | ドメインモデル → 論理データモデル → データベース設計 → [データエンジニアリング](docs/data-engineering.md)   |
| CDC・ストリーミングの検証                    | ドメインモデル → [データ取り込み経路](docs/data-engineering.md#5-データ取り込み経路) → 本文書の「実行方法」 |
| データの生成、量・期間の変更                 | ドメインモデル → [取引シミュレータ](docs/simulator.md)                                                      |
| API の利用、権限設計の確認                   | ドメインモデル → [認証・認可](docs/auth.md) → [`api/openapi.yaml`](api/openapi.yaml)                        |
| Databricks Lakebase Postgres 等への移行      | データエンジニアリング → [プラットフォーム互換性](docs/platform-compatibility.md)                           |
| 用語の意味と英語の確認                       | [用語集](docs/glossary.md)                                                                                  |
| 題材と構成の選定理由の確認                   | [コンセプト](docs/concept.md) → [設計上の決定 (ADR)](docs/decisions/README.md)                              |

## システム構成

```mermaid
C4Container
  title コンテナ図: AWJ Order-to-Cash

  System_Ext(pipeline, "利用者のパイプライン", "取引データを取り込み、変換する")

  System_Boundary(awj, "AWJ Order-to-Cash") {
    Container(api, "API サーバー", "Java, Spring Boot", "業務ルールと権限を検証し、取引を記録する")
    ContainerDb(db, "データベース", "PostgreSQL 18", "取引とイベントを保存する")
    ContainerQueue(topics, "トピック", "Kafka", "行の変更とイベントを種類別に保存する")
    Container(sim, "取引シミュレータ", "Python", "営業や倉庫などの部門として取引を生成する")
    Container(keycloak, "認証基盤", "Keycloak", "アクセストークンを発行する")
    Container(debezium, "CDC コネクタ", "Debezium", "データベースの変更をメッセージに変換する")
  }

  Rel(pipeline, api, "増分抽出", "HTTP")
  Rel(pipeline, db, "増分抽出", "SQL")
  Rel(pipeline, topics, "購読", "Kafka")
  Rel(sim, api, "取引を登録", "HTTP")
  Rel(sim, keycloak, "トークンを取得", "OIDC")
  Rel(api, keycloak, "公開鍵を取得", "HTTP")
  Rel(api, db, "読み書き", "JDBC")
  Rel(debezium, db, "変更を受信", "論理レプリケーション")
  Rel(debezium, topics, "書き込む", "Kafka")

  UpdateRelStyle(pipeline, api, $offsetX="-60", $offsetY="-20")
  UpdateRelStyle(pipeline, db, $offsetX="-90", $offsetY="40")
  UpdateRelStyle(pipeline, topics, $offsetY="-40")
  UpdateRelStyle(api, db, $offsetX="-22", $offsetY="-35")
  UpdateRelStyle(sim, keycloak, $offsetX="-38", $offsetY="15")
  UpdateRelStyle(sim, api, $offsetX="-75")
  UpdateRelStyle(debezium, topics, $offsetX="10")
  UpdateRelStyle(debezium, db, $offsetX="-95", $offsetY="5")
  UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")
```

矢印は、処理を開始する側から相手に向けています。図の表記の詳細は、[ADR-0003](docs/decisions/0003-use-c4-model-for-architecture-diagrams.md#凡例) に記載しています。

CDC、Debezium、Kafka などの用語の意味は、[用語集](docs/glossary.md)に記載しています。与信限度額の変更 1 件が届くまでの流れは、「[変更 1 件が Kafka に届くまで](docs/data-engineering.md#変更-1-件が-kafka-に届くまで)」で確認できます。

シミュレータは、データベースへの直接書込を実施しません。AWJ の営業、倉庫、経理などの部門として API を実行し、業務ルールと権限の検証を通過した取引のみが記録されます。

設計原則は次のとおりです。

- **AdventureWorks への準拠**: 原典にあるテーブルは原典の名前と構造で持ち、変更した点と理由を[データベース設計](docs/database-design.md)に記載する
- **API ファースト**: 機能は最初に `api/src/` の契約として定義し、GUI と CLI は後続で実装する
- **本番相当のセキュリティ**: OIDC で認証し、スコープ、ロール、データ範囲の 3 層で認可する。業務データの各行に更新者を記録する
- **下流工程を考慮した設計**: 業務キー、複数の日付、粒度の異なる明細、時間とともに変化する属性を保持する
- **高度なデータ取り込みへの対応**: API と SQL による増分抽出、行レベルの CDC、ドメインイベントを提供する
- **移植性**: PostgreSQL 18 のコア機能のみを使用する

## 現在の状態

Docker による全体構成で、取引の生成から Kafka への送信までの動作を確認済みです。

| コンポーネント                     | 確認済み                                                                     | 未確認                                      |
| ---------------------------------- | ---------------------------------------------------------------------------- | ------------------------------------------- |
| DB スキーマ (`db/migration/`)      | PostgreSQL 18 でのマイグレーションとスモークテスト                           | —                                           |
| API 契約 (`api/openapi.yaml`)      | OpenAPI 3.1 の仕様検証、結合テストでのレスポンス検証                         | —                                           |
| API サーバー (`api-server/`)       | 結合テスト 31 件 (業務フロー、取引条件、セキュリティ、API の共通規則、契約)  | 負荷試験                                    |
| 認証 (`infra/keycloak/`)           | Keycloak 26 の起動、シミュレータのトークンによる API 実行                    | 人間の利用者によるログイン (利用者は未登録) |
| Python SDK (`sdk/`)                | 全メソッドの要求と API 契約の一致、シミュレータからの API 実行               | シミュレータ以外での使用                    |
| シミュレータ (`simulator/`)        | 規模 0.01 での 20 か月分、規模 0.03 での 34 か月分の生成                     | 規模 1.0                                    |
| CDC (`db/cdc/`, `infra/debezium/`) | 受注・請求書・消込の件数とドメインイベントの総数について、DB と Kafka の一致 | 長時間の連続稼働、障害からの復旧            |
| `docker-compose.yml`               | WSL2 上の Docker Desktop での全コンテナの起動                                | 他の環境                                    |

## 実行方法

実行方法は 3 種類です。

| 方法                            | 対象                                      | 検証状況 |
| ------------------------------- | ----------------------------------------- | -------- |
| A. Docker による全体構成 (推奨) | CDC を含む全コンポーネント                | 確認済み |
| B. Docker を使用しない構成      | データベース、Keycloak、API、シミュレータ | 確認済み |
| C. スキーマとテスト             | データベース、API の結合テスト            | 確認済み |

### A. Docker による全体構成

前提条件は Docker と Docker Compose です。ポート 5432、8080、8081、8083、8180、29092 を使用します。

1. 設定ファイルを作成し、`change-me` をすべて変更する

   ```bash
   cp .env.example .env
   ```

2. データベース、Keycloak、API、Kafka、Debezium を起動する

   ```bash
   docker compose up -d
   ```

3. API の起動を確認する。正常時の応答は `"status":"UP"` を含む

   ```bash
   curl http://localhost:8081/actuator/health
   ```

4. CDC コネクタを登録する。接続エラーが発生した場合は、Kafka Connect の起動完了後に再実行する

   ```bash
   ./infra/debezium/register.sh
   ```

   登録の成功は、コネクタの正常稼働を保証しない。次のコマンドで、各コネクタの `connector` と `tasks` の `state` が `RUNNING` であることを確認する

   ```bash
   curl "http://localhost:8083/connectors?expand=status"
   ```

5. シミュレータを起動する。初回は `SIM_START` の日付を稼働開始日として前日までの取引を一括生成し、その後は実時間で取引を継続的に生成する

   ```bash
   docker compose --profile sim up -d simulator
   ```

6. 進捗を確認する

   ```bash
   docker compose exec simulator o2csim --state /state/o2csim-state.json status
   ```

手順 4 は手順 5 より前に実行してください。ドメインイベントのコネクタは、登録後に発生したイベントだけを送信します。先にシミュレータを起動した場合、それまでのイベントは Kafka に届きません。

生成結果は、次のコマンドで受注の状態別件数として確認できます。

```bash
docker compose exec postgres psql -U o2c_owner -d o2c -c "SELECT status, count(*) FROM sales.sales_order_header GROUP BY status ORDER BY 2 DESC"
```

#### 停止と削除

シミュレータは、停止するまで取引を生成し続けます。中断する場合は、全コンテナを停止します。

```bash
docker compose --profile sim stop
```

再開すると、シミュレータは停止した日の続きから取引を生成します。停止していた期間の取引も、前日の分まで一括で生成します。コネクタの再登録は不要です。

```bash
docker compose --profile sim up -d
```

コンテナを削除する `down` では、残るデータの範囲が変わります。

| コマンド                               | データベースとシミュレータの状態 | Kafka のメッセージとコネクタの登録 |
| -------------------------------------- | -------------------------------- | ---------------------------------- |
| `docker compose --profile sim stop`    | 残る                             | 残る                               |
| `docker compose --profile sim down`    | 残る                             | 消える                             |
| `docker compose --profile sim down -v` | 消える                           | 消える                             |

`down` の後に再開する場合は、手順 2 から実行し、コネクタを再登録します。再登録すると、行の変更のトピックには現在の全行が再送されます。一方、過去のドメインイベントは再送されません。CDC の検証を続ける場合は、`stop` を使用してください。

最初からやり直す場合は `down -v` を実行します。生成した取引はすべて失われ、元に戻せません。`.env` は残るため、その後は手順 2 から実行します。

### B. Docker を使用しない構成

前提条件は PostgreSQL 18、Java 21、Maven、uv、Keycloak 26 です。起動から停止までの手順は、[取引シミュレータの「ローカル環境での実行」](docs/simulator.md#ローカル環境での実行)に記載しています。

### C. スキーマとテスト

スキーマの検証には、ローカルの PostgreSQL 18 (`wal_level=logical`) が必要です。空のデータベースにマイグレーションとサンプルデータを適用し、受注 1 件を入金まで処理するスモークテストを実行します。

```bash
createdb o2c_test
```

```bash
PGDATABASE=o2c_test ./scripts/test-db.sh
```

成功時は、最後に `all assertions passed` を出力します。

API の結合テストは、`o2c_it` データベースを **実行のたびに削除して** 再作成します。接続先は、環境変数 `O2C_TEST_PG` に管理用 DB への JDBC URL を設定して変更できます。既定値は `jdbc:postgresql://localhost:54329/postgres?user=postgres` です。

```bash
(cd api-server && mvn test)
```

検証に使用したデータベースは、テストの終了後も残ります。不要になった場合は削除します。`o2c_it` の接続先を変更した場合は、`-h`、`-p`、`-U` の値も合わせてください。

```bash
dropdb o2c_test
```

```bash
dropdb -h localhost -p 54329 -U postgres o2c_it
```

## コミット時の検査

コミットのたびに、Git の `pre-commit` フックが linter、formatter、型検査、循環的複雑度の計測、資格情報の検査のツールを実行します。続いて `commit-msg` フックが、コミットメッセージの形式を検査します。検査には Java 21、Maven、Docker、[uv](https://docs.astral.sh/uv/) が必要です。リポジトリを複製した後に、フックを 1 回だけ設定します。

```bash
uv tool install pre-commit && pre-commit install
```

違反があると、コミットは中止されます。formatter が修正した場合は、差分を確認して `git add` を実行し、再度コミットします。全ファイルを検査するには、次のコマンドを使用します。

```bash
pre-commit run --all-files
```

資格情報は、CI で全履歴も検査します。同じ検査を手元で実行するには、次のコマンドを使用します。

```bash
pre-commit run betterleaks-history --hook-stage manual --all-files
```

コミットメッセージは [Conventional Commits](https://www.conventionalcommits.org/ja/v1.0.0/) の形式で、英語で記述します。本文には変更の理由を書きます。

```text
fix: reject shipments that exceed the ordered quantity

Over-shipped lines were invoiced in full, so customers were billed for
goods they had not ordered.
```

本リポジトリで加えた規則は [ADR-0012](docs/decisions/0012-use-conventional-commits.md) に記載しています。CI は、`main` に取り込まれていないコミットのメッセージを検査します。同じ検査を手元で実行するには、次のコマンドを使用します。

```bash
pre-commit run commitlint-branch --hook-stage manual
```

対象の言語とツールは [ADR-0004](docs/decisions/0004-choose-linters-and-formatters.md) に、セキュリティの検査は [ADR-0005](docs/decisions/0005-choose-security-scanners.md) に、循環的複雑度の上限は [ADR-0006](docs/decisions/0006-limit-cyclomatic-complexity-with-lizard.md) に記載しています。コードコメントやエラーメッセージなどに使用する言語は、[ADR-0007](docs/decisions/0007-write-explanations-in-japanese.md) で定めています。

## ディレクトリ構成

```text
.
├── api
│   ├── openapi.yaml           # API 契約 (api/src/ を結合した生成物)
│   └── src                    # SSoT となる API 契約 (業務領域ごとに分割)
├── api-server                 # API サーバー (Java 21 / Spring Boot)
├── db
│   ├── cdc                    # パブリケーションと CDC 用ロール (環境ごとに別管理)
│   ├── migration              # スキーマ (Flyway)
│   ├── roles                  # アプリ用・参照用の DB ロール (最小権限)
│   ├── seed
│   │   ├── bootstrap_org.sql  # 組織の初期データ (テリトリー、社員、物流センター、価格表、商品分類)
│   │   └── dev_sample.sql     # 開発用の最小サンプル (少数の商品・得意先)
│   └── tests
│       └── smoke_o2c.sql      # 受注〜消込の E2E テストと制約の否定テスト
├── docs                       # 設計文書
│   └── decisions              # 設計上の重要な決定の記録 (ADR)
├── infra
│   ├── debezium               # CDC コネクタ / outbox コネクタ
│   └── keycloak               # realm 定義
├── sdk                        # API を呼び出す Python SDK
└── simulator                  # 取引シミュレータ (Python)
```

## ライセンス

[MIT License](LICENSE) を適用します。AdventureWorks (MIT) と MADR (MIT または CC0-1.0) から流用した部分と出典は [NOTICE.md](NOTICE.md) に記載しています。
