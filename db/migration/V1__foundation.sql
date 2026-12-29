-- =============================================================================
-- V1: 基盤
--   * スキーマ。最初の 5 つは AdventureWorks のスキーマ (Person、HumanResources、
--     Production、Purchasing、Sales) であり、残りは AdventureWorks にない業務を扱う。
--   * 監査列と主キーの規則
--
-- AdventureWorks との相違点とその理由は、すべて docs/database-design.md に記載している。
--
-- 移植性の規則 (docs/platform-compatibility.md を参照):
--   * PostgreSQL 16 の標準機能だけを使用し、拡張機能を必要としない。
--   * ENUM 型を使用しない。ステータスの列は text と CHECK で定義する。
--     CDC コネクタとレイクハウスの書き込み先で通常の文字列として扱え、
--     ALTER TYPE を使用せずに値を追加できる。
--   * トリガーとストアドプロシージャを使用しない。業務の規則は API のドメインモデルで実装し、
--     データベースは主キー、外部キー、一意制約、CHECK 制約、権限でデータの整合性を守る。
-- =============================================================================

CREATE SCHEMA person;
CREATE SCHEMA human_resources;
CREATE SCHEMA production;
CREATE SCHEMA purchasing;
CREATE SCHEMA sales;
CREATE SCHEMA finance;
CREATE SCHEMA fulfillment;
CREATE SCHEMA billing;
CREATE SCHEMA ar;
CREATE SCHEMA integration;

COMMENT ON SCHEMA person IS 'AdventureWorks の Person: 人、ビジネスエンティティとしての店舗、住所、連絡先、国、都道府県・州。';
COMMENT ON SCHEMA human_resources IS 'AdventureWorks の HumanResources: 従業員と部門。';
COMMENT ON SCHEMA production IS 'AdventureWorks の Production: 商品、原価と定価の履歴、物流センター。';
COMMENT ON SCHEMA purchasing IS 'AdventureWorks の Purchasing: 運送方法。';
COMMENT ON SCHEMA sales IS
'AdventureWorks の Sales: 得意先、テリトリー、通貨、特売、受注。'
'仕切価格の価格表と消費税を追加している。';
COMMENT ON SCHEMA finance IS '自社、会計期間、支払条件 (締日と支払日)。';
COMMENT ON SCHEMA fulfillment IS '出荷と返品。売上は出荷時に計上する。';
COMMENT ON SCHEMA billing IS '請求書。締め請求の請求書と赤伝を含む。';
COMMENT ON SCHEMA ar IS '売掛金: 入金と消込。';
COMMENT ON SCHEMA integration IS 'イベント配信用の outbox と、API の冪等キー。';

-- -----------------------------------------------------------------------------
-- 監査列 (AdventureWorks にあるのは ModifiedDate だけである)。person.business_entity を継承するテーブルと、
-- 親の行に従属する値のテーブルには付けず、継承元または親の行だけに付ける:
--   created_at  timestamptz  追加の処理時刻 (UTC)
--   created_by  text         実行者 (OIDC のユーザー名またはサービスのクライアント ID)
--   updated_at  timestamptz  最後の更新の処理時刻 -> 増分抽出のウォーターマーク
--   updated_by  text
--   row_version integer      楽観ロックの版数。更新ごとに 1 加算し、HTTP の ETag として公開する
--
-- 値は API が設定する (JPA の @Version と Spring Data の監査)。既定値は、SQL で直接登録する初期データに使用する。
-- 稼働中のデータを SQL で直接更新するときは、updated_at、updated_by、row_version も更新する (例: V6)。
--
-- 主キー: API が登録するテーブルの連番は、INCREMENT BY 50 とする。Hibernate がシーケンスを 1 回呼び出すごとに
-- 50 件分の番号を確保し、INSERT をまとめて送信するためである。
-- -----------------------------------------------------------------------------
