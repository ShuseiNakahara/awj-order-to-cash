# CLAUDE.md

## 規約

- コードのコメントと文書は日本語、エラーメッセージ、ログ、コミットメッセージ、テストメソッド名は英語にする (docs/decisions/0007)。
- コミットメッセージは Conventional Commits に従い、本文に変更の理由 (Why) を書く (docs/decisions/0012)。
- main に直接 push しない。短命のブランチから PR を作る。
- 重要な決定は、docs/decisions/ に ADR を追加する。設計のほか、開発ツールと規約の決定も対象とする (docs/decisions/0017)。
- DB 設計は AdventureWorks に従う (docs/decisions/0002)。原典と異なる点と理由は docs/database-design.md に記載する。
- API 設計は Google の AIP に従う。例外は、IETF の仕様か業務の要件がある場合に限る (docs/decisions/0010)。

## 構造

- シミュレータ (simulator/) は DB に直接書き込まず、API (api-server/) だけを通して取引を生成する。API は Python SDK (sdk/) で呼び出し、パスと認証の処理をシミュレータに書かない (docs/decisions/0014)。
- シミュレータの業務は、部門ごとのモジュールに `on_イベント名(sim, when, ...)` の関数として書き、engine.py の `HANDLERS` に登録する。中断後の再実行でも、同じ後続のイベントを予約する。
- 業務の規則と状態の遷移は、エンティティのメソッドに書く。サービスは、検索、参照範囲の検査、保存だけを行う。トリガーは使用しない。
- 更新は `@Transactional` のサービスで行い、集約ルートをリポジトリの `save` か `saveAndFlush` に渡す。このとき、`raise` で登録したドメインイベントを `Outbox` が同じトランザクションで保存し、Debezium が Kafka に送る。`save` を呼ばないとイベントは失われる。
- テーブルは Flyway の SQL で定義し、Hibernate に DDL を生成させない (docs/decisions/0009)。
- 認可のスコープは実行時に api/openapi.yaml から読み込む。ロールはハンドラー、行の参照範囲は `DataScope` で検査する。

## 開発

- API は api/src/ の契約を先に変更し、実装を合わせる。両者の一致は `ContractIT` が検証する。
- api/openapi.yaml は生成物であり、直接編集しない。api/src/ の変更後に `pre-commit run redocly-bundle --all-files` で生成する (ファイルを更新すると失敗と表示される)。パスを追加するときは api/src/openapi.yaml の一覧にも載せる (docs/decisions/0011)。
- 結合テスト: `cd api-server && mvn test` (1 件だけなら `-Dtest='SalesTermsIT#メソッド名'`)。PostgreSQL が必要。接続先は O2C_TEST_PG で指定する。`o2c_it` データベースは毎回削除される。
- SDK のテスト: `cd sdk && uv run pytest`。
- シミュレータのテスト: `cd simulator && uv run pytest` (1 件だけなら `tests/test_names.py::関数名`)。
- スキーマのテスト: 空の DB に対して `PGDATABASE=o2c_test ./scripts/test-db.sh`。
- コミット前に pre-commit のチェックを通す (`pre-commit run --all-files`)。
