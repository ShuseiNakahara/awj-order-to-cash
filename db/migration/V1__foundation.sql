-- =============================================================================
-- V1: 基盤
--   * スキーマ。最初の 5 つは AdventureWorks のスキーマ (Person、HumanResources、
--     Production、Purchasing、Sales) であり、残りは AdventureWorks にない業務を扱う。
--   * 共通のトリガー関数 (監査列と楽観ロック)
--
-- AdventureWorks との相違点とその理由は、すべて docs/database-design.md に記載している。
--
-- 移植性の規則 (docs/platform-compatibility.md を参照):
--   * PostgreSQL 16 の標準機能だけを使用し、拡張機能を必要としない。
--   * ENUM 型を使用しない。ステータスの列は text と CHECK で定義する。
--     CDC コネクタとレイクハウスの書き込み先で通常の文字列として扱え、
--     ALTER TYPE を使用せずに値を追加できる。
--   * PL/pgSQL は、小さく決定的なトリガーにだけ使用する。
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
-- 監査列 (更新されるすべての業務テーブルに付ける。AdventureWorks にあるのは ModifiedDate だけである):
--   created_at  timestamptz  追加の処理時刻 (サーバーの時計、UTC)
--   created_by  text         実行者 (OIDC の "sub" またはサービスのクライアント ID)
--   updated_at  timestamptz  最後の更新の処理時刻 -> CDC と増分抽出のウォーターマーク
--   updated_by  text
--   row_version integer      楽観ロックの版数。HTTP の ETag として公開する
--
-- 共通関数は、AdventureWorks の dbo に相当する public に配置する。
-- -----------------------------------------------------------------------------
CREATE FUNCTION public.tg_touch_row()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    -- プールされた同じセッションで以前に SET LOCAL を実行していると、
    -- current_setting は NULL ではなく '' を返すため、NULLIF を使用する。
    v_principal text := NULLIF(current_setting('app.principal', true), '');
BEGIN
    IF TG_OP = 'INSERT' THEN
        NEW.created_at  := COALESCE(NEW.created_at, clock_timestamp());
        NEW.updated_at  := NEW.created_at;
        NEW.created_by  := COALESCE(NEW.created_by, v_principal, session_user);
        NEW.updated_by  := NEW.created_by;
        NEW.row_version := 1;
    ELSE
        NEW.created_at  := OLD.created_at;
        NEW.created_by  := OLD.created_by;
        NEW.updated_at  := clock_timestamp();
        NEW.updated_by  := COALESCE(v_principal, session_user);
        NEW.row_version := OLD.row_version + 1;
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON FUNCTION public.tg_touch_row() IS
'Maintains created_*/updated_*/row_version. The API sets the transaction-local GUC app.principal '
'(SET LOCAL app.principal = <sub>) so that the acting user is recorded on every row and thus in every CDC event.';

-- テーブルに監査列とそのトリガーを追加する。
CREATE FUNCTION public.add_audit(p_table regclass)
RETURNS void
LANGUAGE plpgsql
AS $$
BEGIN
    EXECUTE format(
        'ALTER TABLE %s ADD created_at timestamptz NOT NULL, ADD created_by text NOT NULL, '
        'ADD updated_at timestamptz NOT NULL, ADD updated_by text NOT NULL, ADD row_version integer NOT NULL', p_table);
    EXECUTE format(
        'CREATE TRIGGER trg_touch_row BEFORE INSERT OR UPDATE ON %s '
        'FOR EACH ROW EXECUTE FUNCTION public.tg_touch_row()', p_table);
END;
$$;
