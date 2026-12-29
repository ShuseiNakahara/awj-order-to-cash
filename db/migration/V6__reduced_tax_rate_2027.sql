-- =============================================================================
-- V6: 飲食料品の消費税率を、2027年4月1日から2029年3月31日まで 1% に引き下げる。
--   根拠: 国税庁「飲食料品に係る２年間の消費税率引下げに関するＱ＆Ａ」(令和8年12月改訂) 問1-1、問1-3
--   https://www.nta.go.jp/taxes/shiraberu/zeimokubetsu/shohi/keigenzeiritsu/pdf/0026008-127_qa.pdf
--   適用する税率は、受注日ではなく出荷日で決まる。返品には、元の出荷日の税率を適用する (問1-5)。
-- =============================================================================
UPDATE sales.sales_tax_rate SET
    end_date = '2027-03-31',
    updated_at = CURRENT_TIMESTAMP,
    updated_by = CURRENT_USER,
    row_version = row_version + 1
WHERE tax_category_code = 'REDUCED' AND start_date = '2019-10-01';

INSERT INTO sales.sales_tax_rate (tax_category_code, start_date, end_date, tax_rate) VALUES
    ('REDUCED', '2027-04-01', '2029-03-31', 0.01),
    ('REDUCED', '2029-04-01', NULL, 0.08);

COMMENT ON COLUMN sales.sales_order_detail.tax_rate IS
'受注日時点の税率。受注の税額の見積りと、未出荷分の与信の計算に使用する。請求には出荷日の税率を適用する。';
