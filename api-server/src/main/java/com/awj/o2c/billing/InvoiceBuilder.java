package com.awj.o2c.billing;

import com.awj.o2c.common.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 出荷明細と返品明細から、請求書または赤伝を 1 件作成して発行する。 税率は出荷日で決まり、返品には元の出荷日の税率を適用する。 消費税は適格請求書の規則に従い、明細ごとではなく、1
 * 枚につき税率ごとに 1 回だけ端数を切り捨てる。
 */
@Component
public class InvoiceBuilder {
  private final JdbcClient jdbc;
  private final EntityManager em;
  private final Outbox outbox;
  private final Refs refs;

  public InvoiceBuilder(JdbcClient jdbc, EntityManager em, Outbox outbox, Refs refs) {
    this.refs = refs;
    this.jdbc = jdbc;
    this.em = em;
    this.outbox = outbox;
  }

  record Term(
      String code,
      String method,
      Integer closingDay,
      int monthOffset,
      Integer paymentDay,
      Integer netDays) {}

  record CustomerCtx(long id, String code, String currency, Term term) {}

  CustomerCtx customer(long customerId) {
    return jdbc.sql(
            """
            SELECT c.customer_id, c.account_number, c.currency_code, t.payment_term_code, t.billing_method,
                   t.closing_day, t.payment_month_offset, t.payment_day, t.net_days
            FROM sales.customer c JOIN finance.payment_term t ON t.payment_term_code = c.payment_term_code
            WHERE c.customer_id = :c
            """)
        .param("c", customerId)
        .query((rs, i) ->
            new CustomerCtx(
                rs.getLong(1),
                rs.getString(2),
                rs.getString(3).trim(),
                new Term(
                    rs.getString(4),
                    rs.getString(5),
                    (Integer) rs.getObject(6),
                    rs.getInt(7),
                    (Integer) rs.getObject(8),
                    (Integer) rs.getObject(9))))
        .single();
  }

  static LocalDate dueDate(Term t, LocalDate invoiceDate) {
    if (t.method().equals("PER_SHIPMENT")) return invoiceDate.plusDays(t.netDays());
    LocalDate month = invoiceDate.plusMonths(t.monthOffset());
    return month.withDayOfMonth(Math.min(t.paymentDay(), month.lengthOfMonth()));
  }

  public record Issued(
      long invoiceId, String invoiceNumber, String invoiceType, BigDecimal total) {}

  /**
   * 指定された明細の請求書または赤伝を発行する。
   *
   * @param type INVOICE (出荷明細) または CREDIT_MEMO (返品明細)
   */
  public Issued issue(
      String type,
      long customerId,
      Long billingRunId,
      LocalDate periodStart,
      LocalDate periodEnd,
      LocalDate invoiceDate,
      List<Long> shipmentLineIds,
      List<Long> returnLineIds,
      Long salesReturnId) {
    // 以下の SQL が、出荷と返品の未反映の変更を読めるようにする
    em.flush();
    CustomerCtx c = customer(customerId);
    int minor = BusinessCalendar.minorUnit(c.currency());
    long billTo =
        jdbc.sql(
                """
                SELECT a.address_id FROM sales.customer c
                JOIN person.business_entity_address ba ON ba.business_entity_id = c.store_id
                JOIN person.address_type t ON t.address_type_id = ba.address_type_id AND t.name = 'Billing'
                JOIN person.address a ON a.address_id = ba.address_id
                WHERE c.customer_id = :c ORDER BY a.address_code LIMIT 1
                """)
            .param("c", customerId)
            .query(Long.class)
            .single();
    Refs.CurrencyRate rate = refs.currencyRate(c.currency(), invoiceDate);
    String number =
        Refs.nextNumber(
            jdbc, type.equals("INVOICE") ? "INV" : "CM", invoiceDate, "billing.invoice_number_seq");
    Long originalInvoice = null;
    if (salesReturnId != null) {
      originalInvoice =
          jdbc.sql(
                  """
                  SELECT max(il.invoice_id) FROM billing.invoice_detail il
                  JOIN billing.invoice_header i ON i.invoice_id = il.invoice_id AND i.status = 'ISSUED' AND i.invoice_type = 'INVOICE'
                  JOIN fulfillment.sales_return_detail rl ON rl.shipment_detail_id = il.shipment_detail_id
                  WHERE rl.sales_return_id = :r
                  """)
              .param("r", salesReturnId)
              .query(Long.class)
              .optional()
              .orElse(null);
    }
    long invoiceId =
        jdbc.sql(
                """
                INSERT INTO billing.invoice_header (invoice_number, invoice_type, customer_id, bill_to_address_id, billing_run_id,
                    original_invoice_id, sales_return_id, billing_period_start, billing_period_end, invoice_date, due_date,
                    currency_code, currency_rate_id, exchange_rate_to_jpy, sub_total, tax_amt, total_due)
                VALUES (:n, :type, :c, :bill, :run, :orig, :ret, :ps, :pe, :d, :due, :cur, :rateId, :rate, 0, 0, 0)
                RETURNING invoice_id
                """)
            .param("n", number)
            .param("type", type)
            .param("c", customerId)
            .param("bill", billTo)
            .param("run", billingRunId)
            .param("orig", originalInvoice)
            .param("ret", salesReturnId)
            .param("ps", periodStart)
            .param("pe", periodEnd)
            .param("d", invoiceDate)
            .param("due", dueDate(c.term(), invoiceDate))
            .param("cur", c.currency())
            .param("rateId", rate.entity() == null ? null : rate.entity().getId())
            .param("rate", rate.toJpy())
            .query(Long.class)
            .single();

    // 税率を LEFT JOIN で取得し、該当する期間がない場合は、明細を落とさず NOT NULL 制約で失敗させる
    jdbc.sql(
            """
            INSERT INTO billing.invoice_detail (invoice_id, line_number, source_type, shipment_detail_id, sales_return_detail_id,
                product_id, description, quantity, unit_price, line_total, tax_category_code, tax_rate)
            SELECT :inv, row_number() OVER (ORDER BY src.sort1, src.sort2), src.source_type, src.shipment_detail_id,
                   src.sales_return_detail_id, src.product_id, src.description, src.qty, src.price,
                   round(src.qty * src.price, :minor), src.tax_category_code, src.tax_rate
            FROM (
                SELECT 'SHIPMENT' AS source_type, sl.shipment_detail_id, NULL::bigint AS sales_return_detail_id, sl.product_id,
                       p.name AS description, sl.quantity AS qty,
                       round(ol.unit_price * (1 - ol.unit_price_discount), 4) AS price, ol.tax_category_code, tr.tax_rate,
                       s.ship_date AS sort1, sl.shipment_detail_id AS sort2
                FROM fulfillment.shipment_detail sl
                JOIN fulfillment.shipment_header s ON s.shipment_id = sl.shipment_id
                JOIN sales.sales_order_detail ol ON ol.sales_order_detail_id = sl.sales_order_detail_id
                LEFT JOIN sales.sales_tax_rate tr ON tr.tax_category_code = ol.tax_category_code
                  AND tr.start_date <= s.ship_date AND (tr.end_date IS NULL OR tr.end_date >= s.ship_date)
                JOIN production.product p ON p.product_id = sl.product_id
                WHERE sl.shipment_detail_id = ANY(:sl)
                UNION ALL
                SELECT 'RETURN', NULL, rl.sales_return_detail_id, sl.product_id, '返品 ' || p.name, -rl.quantity,
                       round(ol.unit_price * (1 - ol.unit_price_discount), 4), ol.tax_category_code, tr.tax_rate,
                       r.received_date, rl.sales_return_detail_id
                FROM fulfillment.sales_return_detail rl
                JOIN fulfillment.sales_return_header r ON r.sales_return_id = rl.sales_return_id
                JOIN fulfillment.shipment_detail sl ON sl.shipment_detail_id = rl.shipment_detail_id
                JOIN fulfillment.shipment_header s ON s.shipment_id = sl.shipment_id
                JOIN sales.sales_order_detail ol ON ol.sales_order_detail_id = sl.sales_order_detail_id
                LEFT JOIN sales.sales_tax_rate tr ON tr.tax_category_code = ol.tax_category_code
                  AND tr.start_date <= s.ship_date AND (tr.end_date IS NULL OR tr.end_date >= s.ship_date)
                JOIN production.product p ON p.product_id = sl.product_id
                WHERE rl.sales_return_detail_id = ANY(:rl)
            ) src
            """)
        .param("inv", invoiceId)
        .param("minor", minor)
        .param("sl", shipmentLineIds.toArray(Long[]::new))
        .param("rl", returnLineIds.toArray(Long[]::new))
        .update();

    jdbc.sql(
            """
            INSERT INTO billing.invoice_tax_summary (invoice_id, tax_category_code, tax_rate, taxable_amount, tax_amt)
            SELECT :inv, tax_category_code, tax_rate, sum(line_total), trunc(sum(line_total) * tax_rate, :minor)
            FROM billing.invoice_detail WHERE invoice_id = :inv GROUP BY tax_category_code, tax_rate
            """)
        .param("inv", invoiceId)
        .param("minor", minor)
        .update();

    // 鏡 (前回請求額からの繰越)。締め請求の請求書にだけ記載する
    BigDecimal previous = null, received = null, carried = null;
    if (billingRunId != null && type.equals("INVOICE")) {
      record Prev(BigDecimal total, LocalDate end) {}
      Prev prev =
          jdbc.sql(
                  """
                  SELECT total_due, billing_period_end FROM billing.invoice_header
                  WHERE customer_id = :c AND invoice_type = 'INVOICE' AND billing_run_id IS NOT NULL
                    AND status = 'ISSUED' AND invoice_id <> :inv
                  ORDER BY billing_period_end DESC LIMIT 1
                  """)
              .param("c", customerId)
              .param("inv", invoiceId)
              .query((rs, i) -> new Prev(rs.getBigDecimal(1), rs.getObject(2, LocalDate.class)))
              .optional()
              .orElse(new Prev(BigDecimal.ZERO, null));
      previous = prev.total();
      received =
          jdbc.sql(
                  """
                  SELECT COALESCE(sum(a.applied_amount), 0) FROM ar.receipt_application a
                  JOIN billing.invoice_header i ON i.invoice_id = a.invoice_id
                  WHERE i.customer_id = :c AND a.application_type = 'INVOICE'
                    AND (CAST(:from AS date) IS NULL OR a.applied_date > CAST(:from AS date)) AND a.applied_date <= :to
                  """)
              .param("c", customerId)
              .param("from", prev.end())
              .param("to", periodEnd)
              .query(BigDecimal.class)
              .single();
      carried = previous.subtract(received);
    }

    Issued issued =
        jdbc.sql(
                """
                WITH t AS (SELECT sum(taxable_amount) AS sub, sum(tax_amt) AS tax
                           FROM billing.invoice_tax_summary WHERE invoice_id = :inv)
                UPDATE billing.invoice_header i SET sub_total = t.sub, tax_amt = t.tax, total_due = t.sub + t.tax,
                    previous_billed_amount = :prev, received_amount = :recv, carried_forward_amount = :carry,
                    status = 'ISSUED', issued_at = clock_timestamp()
                FROM t WHERE i.invoice_id = :inv
                RETURNING i.invoice_id, i.invoice_number, i.invoice_type, i.total_due
                """)
            .param("inv", invoiceId)
            .param("prev", previous)
            .param("recv", received)
            .param("carry", carried)
            .query((rs, i) ->
                new Issued(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4)))
            .single();

    outbox.publish(
        "Invoice",
        number,
        type.equals("INVOICE") ? "InvoiceIssued" : "CreditMemoIssued",
        invoiceDate,
        Outbox.payload(
            "invoiceNumber",
            number,
            "invoiceType",
            type,
            "accountNumber",
            c.code(),
            "invoiceDate",
            invoiceDate,
            "dueDate",
            dueDate(c.term(), invoiceDate),
            "currencyCode",
            c.currency(),
            "totalDue",
            Money.str(issued.total())));
    return issued;
  }

  /** SHIPPED の受注のうち、すべての出荷明細が請求済みのものを CLOSED にする。 */
  public void closeFullyInvoicedOrders(long customerId) {
    jdbc.sql(
            """
            UPDATE sales.sales_order_header o SET status = 'CLOSED'
            WHERE o.customer_id = :c AND o.status = 'SHIPPED'
              AND NOT EXISTS (
                  SELECT 1 FROM fulfillment.shipment_header s
                  JOIN fulfillment.shipment_detail sl ON sl.shipment_id = s.shipment_id
                  WHERE s.sales_order_id = o.sales_order_id AND s.status IN ('SHIPPED', 'DELIVERED')
                    AND NOT EXISTS (SELECT 1 FROM billing.invoice_detail il
                                    JOIN billing.invoice_header i ON i.invoice_id = il.invoice_id AND i.status <> 'VOID'
                                    WHERE il.shipment_detail_id = sl.shipment_detail_id))
            """)
        .param("c", customerId)
        .update();
  }
}
