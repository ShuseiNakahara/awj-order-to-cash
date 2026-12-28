-- =============================================================================
-- スモークテスト: 1 件の受注を受注から入金まで処理し、データベース自体が検査する制約の
-- 異常系も確認する。最後にロールバックするため、繰り返し実行できる。
-- 前提条件: マイグレーション、db/seed/bootstrap_org.sql、db/seed/dev_sample.sql
--   psql -v ON_ERROR_STOP=1 -f db/tests/smoke_o2c.sql
-- =============================================================================
BEGIN;
SELECT set_config('app.principal', 'smoke-test', TRUE);

DO $$
DECLARE
    v_cust     sales.customer%ROWTYPE;
    v_addr     bigint;
    v_rep      bigint;
    v_ship     bigint;
    v_wh       bigint;
    v_so       bigint;
    v_l_bike   bigint;
    v_l_gel    bigint;
    v_shp      bigint;
    v_inv      bigint;
    v_rcpt     bigint;
    v_app      bigint;
    v_total    numeric;
    v_open     numeric;
    v_hist     text;
    v_failed   boolean;
BEGIN
    SELECT * INTO v_cust FROM sales.customer WHERE account_number = 'C000001';
    SELECT address_id INTO v_addr FROM person.address WHERE address_code = 'C000001-HQ';
    SELECT sales_person_id INTO v_rep FROM sales.store WHERE business_entity_id = v_cust.store_id;
    SELECT ship_method_id INTO v_ship FROM purchasing.ship_method WHERE ship_method_code = 'CARRIER_A';
    SELECT location_id INTO v_wh FROM production.location WHERE location_code = 'WH-KANTO';

    ----------------------------------------------------------------- 受注
    INSERT INTO sales.sales_order_header (sales_order_number, customer_id, bill_to_address_id, ship_to_address_id, territory_id,
        sales_person_id, price_list_id, payment_term_code, currency_code, exchange_rate_to_jpy, order_channel,
        purchase_order_number, order_date, due_date)
    VALUES ('SO-202612-' || lpad(nextval('sales.sales_order_number_seq')::text, 6, '0'), v_cust.customer_id, v_addr, v_addr,
        v_cust.territory_id, v_rep, v_cust.price_list_id, v_cust.payment_term_code, 'JPY', 1,
        'WEB', 'PO-9001', '2026-12-01', '2026-12-10')
    RETURNING sales_order_id INTO v_so;

    INSERT INTO sales.sales_order_detail (sales_order_id, line_number, product_id, special_offer_id, location_id, unit_measure_code, order_qty,
        unit_list_price, unit_price, line_total, tax_category_code, tax_rate)
    SELECT v_so, l.n, p.product_id, o.special_offer_id, v_wh, 'EA', l.q, pli.unit_price, pli.unit_price, l.q * pli.unit_price,
           p.tax_category_code, r.tax_rate
    FROM (VALUES (1, 'BK-R93R-56', 2), (2, 'NG-GEL-24', 10)) l(n, product_number, q)
    JOIN production.product p ON p.product_number = l.product_number
    JOIN sales.price_list_item pli ON pli.product_id = p.product_id AND pli.price_list_id = v_cust.price_list_id
         AND date '2026-12-01' >= pli.start_date AND (pli.end_date IS NULL OR date '2026-12-01' <= pli.end_date)
    JOIN sales.sales_tax_rate r ON r.tax_category_code = p.tax_category_code
         AND date '2026-12-01' >= r.start_date AND (r.end_date IS NULL OR date '2026-12-01' <= r.end_date)
    JOIN sales.special_offer o ON o.special_offer_code = 'NO_DISCOUNT';

    SELECT sales_order_detail_id INTO v_l_bike FROM sales.sales_order_detail WHERE sales_order_id = v_so AND line_number = 1;
    SELECT sales_order_detail_id INTO v_l_gel  FROM sales.sales_order_detail WHERE sales_order_id = v_so AND line_number = 2;

    UPDATE sales.sales_order_header so SET
        sub_total = t.sub, tax_amt = t.tax, total_due = t.sub + t.tax
    FROM (SELECT sum(line_total) sub, sum(floor(line_total * tax_rate)) tax
          FROM sales.sales_order_detail WHERE sales_order_id = v_so) t
    WHERE so.sales_order_id = v_so;

    ASSERT (SELECT sub_total FROM sales.sales_order_header WHERE sales_order_id = v_so) = 545480, 'order subtotal';

    UPDATE sales.sales_order_header SET status = 'CONFIRMED' WHERE sales_order_id = v_so;

    -------------------------------------------------------- 出荷 1 (分納)
    INSERT INTO fulfillment.shipment_header (shipment_number, sales_order_id, location_id, ship_to_address_id, ship_method_id,
        status, planned_ship_date, ship_date, posting_date, picked_at, shipped_at)
    VALUES ('SH-' || nextval('fulfillment.shipment_number_seq'), v_so, v_wh, v_addr, v_ship,
        'SHIPPED', '2026-12-03', '2026-12-03', '2026-12-03', now(), now())
    RETURNING shipment_id INTO v_shp;
    INSERT INTO fulfillment.shipment_detail (shipment_id, line_number, sales_order_detail_id, product_id, quantity, standard_cost)
    SELECT v_shp, row_number() OVER (), sol.sales_order_detail_id, sol.product_id, q.qty, p.standard_cost
    FROM (VALUES (v_l_bike, 1), (v_l_gel, 10)) q(line_id, qty)
    JOIN sales.sales_order_detail sol ON sol.sales_order_detail_id = q.line_id
    JOIN production.product p ON p.product_id = sol.product_id;
    UPDATE sales.sales_order_detail SET shipped_qty = 1,  line_status = 'PARTIALLY_SHIPPED' WHERE sales_order_detail_id = v_l_bike;
    UPDATE sales.sales_order_detail SET shipped_qty = 10, line_status = 'SHIPPED'           WHERE sales_order_detail_id = v_l_gel;
    UPDATE sales.sales_order_header SET status = 'PARTIALLY_SHIPPED' WHERE sales_order_id = v_so;

    ----------------------------------------------------------- 出荷 2
    INSERT INTO fulfillment.shipment_header (shipment_number, sales_order_id, location_id, ship_to_address_id, ship_method_id,
        status, planned_ship_date, ship_date, posting_date, picked_at, shipped_at)
    VALUES ('SH-' || nextval('fulfillment.shipment_number_seq'), v_so, v_wh, v_addr, v_ship,
        'SHIPPED', '2026-12-08', '2026-12-08', '2026-12-08', now(), now())
    RETURNING shipment_id INTO v_shp;
    INSERT INTO fulfillment.shipment_detail (shipment_id, line_number, sales_order_detail_id, product_id, quantity, standard_cost)
    SELECT v_shp, 1, v_l_bike, product_id, 1, 215000 FROM sales.sales_order_detail WHERE sales_order_detail_id = v_l_bike;
    UPDATE sales.sales_order_detail SET shipped_qty = 2, line_status = 'SHIPPED' WHERE sales_order_detail_id = v_l_bike;
    UPDATE sales.sales_order_header SET status = 'SHIPPED' WHERE sales_order_id = v_so;

    --------------------------------------- 締め請求の請求書 (月末締め)
    INSERT INTO billing.invoice_header (invoice_number, invoice_type, customer_id, bill_to_address_id, billing_period_start,
        billing_period_end, invoice_date, due_date, currency_code, exchange_rate_to_jpy, sub_total, tax_amt, total_due)
    VALUES ('INV-' || nextval('billing.invoice_number_seq'), 'INVOICE', v_cust.customer_id, v_addr,
        '2026-12-01', '2026-12-31', '2026-12-31', '2027-01-31', 'JPY', 1, 0, 0, 0)
    RETURNING invoice_id INTO v_inv;

    INSERT INTO billing.invoice_detail (invoice_id, line_number, source_type, shipment_detail_id, product_id, description,
        quantity, unit_price, line_total, tax_category_code, tax_rate)
    SELECT v_inv, row_number() OVER (ORDER BY shl.shipment_detail_id), 'SHIPMENT', shl.shipment_detail_id, shl.product_id, p.name,
           shl.quantity, sol.unit_price, shl.quantity * sol.unit_price, sol.tax_category_code, r.tax_rate
    FROM fulfillment.shipment_detail shl
    JOIN fulfillment.shipment_header sh ON sh.shipment_id = shl.shipment_id
    JOIN sales.sales_order_detail sol ON sol.sales_order_detail_id = shl.sales_order_detail_id
    JOIN sales.sales_tax_rate r ON r.tax_category_code = sol.tax_category_code
         AND sh.ship_date >= r.start_date AND (r.end_date IS NULL OR sh.ship_date <= r.end_date)
    JOIN production.product p ON p.product_id = shl.product_id
    WHERE sh.sales_order_id = v_so;

    -- 税率ごとに 1 回だけ丸める (インボイス制度)
    INSERT INTO billing.invoice_tax_summary (invoice_id, tax_category_code, tax_rate, taxable_amount, tax_amt)
    SELECT v_inv, tax_category_code, tax_rate, sum(line_total), floor(sum(line_total) * tax_rate)
    FROM billing.invoice_detail WHERE invoice_id = v_inv GROUP BY tax_category_code, tax_rate;

    UPDATE billing.invoice_header i SET sub_total = s.sub, tax_amt = s.tax, total_due = s.sub + s.tax,
           status = 'ISSUED', issued_at = now()
    FROM (SELECT sum(taxable_amount) sub, sum(tax_amt) tax FROM billing.invoice_tax_summary WHERE invoice_id = v_inv) s
    WHERE i.invoice_id = v_inv
    RETURNING i.total_due INTO v_total;

    ASSERT v_total = 599466, format('invoice total expected 599466, got %s', v_total);

    UPDATE sales.sales_order_header SET status = 'CLOSED' WHERE sales_order_id = v_so;

    --------------------------------------- 振込手数料を差し引いた入金 (先方負担)
    INSERT INTO ar.receipt (receipt_number, receipt_date, payment_method, bank_account_code, payer_name,
        customer_id, currency_code, amount, status)
    VALUES ('RC-' || nextval('ar.receipt_number_seq'), '2027-01-29', 'BANK_TRANSFER', 'MAIN-001', 'ｶ)ｻﾝﾌﾟﾙｻｲｸﾙﾄｳｷﾖｳ',
        v_cust.customer_id, 'JPY', v_total - 660, 'APPLIED')
    RETURNING receipt_id INTO v_rcpt;

    INSERT INTO ar.receipt_application (receipt_id, invoice_id, application_type, applied_amount, applied_date, created_by)
    VALUES (v_rcpt, v_inv, 'INVOICE',  v_total - 660, '2027-01-29', 'smoke-test'),
           (v_rcpt, v_inv, 'BANK_FEE', 660,           '2027-01-29', 'smoke-test');

    SELECT open_amount INTO v_open FROM ar.v_invoice_open_item WHERE invoice_id = v_inv;
    ASSERT v_open = 0, format('open amount expected 0, got %s', v_open);

    ----------------------------------------------- ステータス履歴の完全性
    SELECT string_agg(to_status, '>' ORDER BY sales_order_status_history_id) INTO v_hist
    FROM sales.sales_order_status_history WHERE sales_order_id = v_so;
    ASSERT v_hist = 'DRAFT>CONFIRMED>PARTIALLY_SHIPPED>SHIPPED>CLOSED', 'status history: ' || v_hist;
    ASSERT (SELECT bool_and(changed_by = 'smoke-test') FROM sales.sales_order_status_history WHERE sales_order_id = v_so),
           'principal recorded on history';
    ASSERT (SELECT row_version FROM sales.sales_order_header WHERE sales_order_id = v_so) = 6, 'row_version increments';

    ------------------------------------ 軽減税率の期間 (境界の日を含む)
    ASSERT (SELECT array_agg(r.tax_rate ORDER BY d) FROM unnest(ARRAY[
                date '2027-03-31', '2027-04-01', '2029-03-31', '2029-04-01']) d
            JOIN sales.sales_tax_rate r ON r.tax_category_code = 'REDUCED'
                 AND d >= r.start_date AND (r.end_date IS NULL OR d <= r.end_date)) = ARRAY[0.08, 0.01, 0.01, 0.08],
           'reduced rate is 1% from 2027-04-01 to 2029-03-31';

    ------------------------------------------------------ 異常系のテスト
    v_failed := false;
    BEGIN
        UPDATE sales.sales_order_header SET status = 'CONFIRMED' WHERE sales_order_id = v_so;   -- CLOSED -> CONFIRMED
    EXCEPTION WHEN check_violation THEN v_failed := true;
    END;
    ASSERT v_failed, 'illegal status transition must be rejected';

    v_failed := false;
    BEGIN
        UPDATE ar.receipt_application SET applied_amount = 1 WHERE receipt_id = v_rcpt;
    EXCEPTION WHEN restrict_violation THEN v_failed := true;
    END;
    ASSERT v_failed, 'receipt_application must be append-only';

    v_failed := false;
    BEGIN
        UPDATE sales.sales_order_detail SET cancelled_qty = 1 WHERE sales_order_detail_id = v_l_bike;  -- 出荷済み 2 + 取消 1 > 2
    EXCEPTION WHEN check_violation THEN v_failed := true;
    END;
    ASSERT v_failed, 'shipped + cancelled must not exceed ordered';

    -- 消込の取り消しは許可される (追加だけによる訂正)
    SELECT receipt_application_id INTO v_app FROM ar.receipt_application WHERE receipt_id = v_rcpt AND application_type = 'BANK_FEE';
    INSERT INTO ar.receipt_application (receipt_id, invoice_id, application_type, applied_amount, applied_date,
        reverses_application_id, created_by)
    VALUES (v_rcpt, v_inv, 'BANK_FEE', -660, '2027-01-30', v_app, 'smoke-test');
    SELECT open_amount INTO v_open FROM ar.v_invoice_open_item WHERE invoice_id = v_inv;
    ASSERT v_open = 660, 'reversal reopens the bank fee';

    -- 同じトランザクションの outbox イベント
    INSERT INTO integration.outbox_event (aggregate_type, aggregate_id, event_type, business_date, principal, payload)
    SELECT 'SalesOrder', sales_order_number, 'SalesOrderClosed', '2026-12-31', 'smoke-test',
           jsonb_build_object('salesOrderNumber', sales_order_number, 'totalDue', total_due)
    FROM sales.sales_order_header WHERE sales_order_id = v_so;

    RAISE NOTICE 'smoke_o2c: all assertions passed';
END $$;

ROLLBACK;
