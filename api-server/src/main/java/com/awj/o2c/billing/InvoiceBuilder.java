package com.awj.o2c.billing;

import com.awj.o2c.common.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Builds and issues one invoice or credit memo from shipment lines and/or
 * return lines. Tax follows the qualified invoice rules (適格請求書): one
 * truncation per tax rate per document, never per line.
 */
@Component
public class InvoiceBuilder {
    private final JdbcClient jdbc;
    private final Outbox outbox;

    public InvoiceBuilder(JdbcClient jdbc, Outbox outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    record Term(String code, String method, Integer closingDay, int monthOffset, Integer paymentDay, Integer netDays) {}

    record CustomerCtx(long id, String code, String currency, Term term) {}

    CustomerCtx customer(long customerId) {
        return jdbc.sql("""
                SELECT c.customer_id, c.customer_code, c.currency_code, t.payment_term_code, t.billing_method,
                       t.closing_day, t.payment_month_offset, t.payment_day, t.net_days
                FROM mdm.customer c JOIN ref.payment_term t ON t.payment_term_code = c.payment_term_code
                WHERE c.customer_id = :c
                """).param("c", customerId)
            .query((rs, i) -> new CustomerCtx(rs.getLong(1), rs.getString(2), rs.getString(3).trim(),
                new Term(rs.getString(4), rs.getString(5), (Integer) rs.getObject(6), rs.getInt(7),
                    (Integer) rs.getObject(8), (Integer) rs.getObject(9))))
            .single();
    }

    static LocalDate dueDate(Term t, LocalDate invoiceDate) {
        if (t.method().equals("PER_SHIPMENT")) return invoiceDate.plusDays(t.netDays());
        LocalDate month = invoiceDate.plusMonths(t.monthOffset());
        return month.withDayOfMonth(Math.min(t.paymentDay(), month.lengthOfMonth()));
    }

    public record Issued(long invoiceId, String invoiceNumber, String invoiceType, BigDecimal total) {}

    /**
     * @param type INVOICE (shipment lines) or CREDIT_MEMO (return lines)
     */
    public Issued issue(String type, long customerId, Long billingRunId, LocalDate periodStart, LocalDate periodEnd,
                        LocalDate invoiceDate, List<Long> shipmentLineIds, List<Long> returnLineIds, Long salesReturnId) {
        CustomerCtx c = customer(customerId);
        int minor = BusinessCalendar.minorUnit(c.currency());
        long billTo = jdbc.sql("""
                SELECT customer_site_id FROM mdm.customer_site
                WHERE customer_id = :c AND site_usage IN ('BILL_TO', 'BOTH') AND is_active ORDER BY site_code LIMIT 1
                """).param("c", customerId).query(Long.class).single();
        BigDecimal rate = c.currency().equals("JPY") ? BigDecimal.ONE : jdbc.sql("""
                SELECT rate_to_jpy FROM ref.exchange_rate WHERE currency_code = :cur AND rate_date <= :d
                ORDER BY rate_date DESC LIMIT 1
                """).param("cur", c.currency()).param("d", invoiceDate).query(BigDecimal.class).optional()
            .orElseThrow(() -> ApiException.unprocessable("exchange-rate", "No exchange rate for " + c.currency()));
        String prefix = type.equals("INVOICE") ? "INV-" : "CM-";
        String number = prefix + invoiceDate.format(DateTimeFormatter.ofPattern("yyyyMM")) + "-"
            + String.format("%06d", jdbc.sql("SELECT nextval('billing.invoice_number_seq')").query(Long.class).single());
        Long originalInvoice = null;
        if (salesReturnId != null) {
            originalInvoice = jdbc.sql("""
                    SELECT max(il.invoice_id) FROM billing.invoice_line il
                    JOIN billing.invoice i ON i.invoice_id = il.invoice_id AND i.status = 'ISSUED' AND i.invoice_type = 'INVOICE'
                    JOIN fulfillment.sales_return_line rl ON rl.shipment_line_id = il.shipment_line_id
                    WHERE rl.sales_return_id = :r
                    """).param("r", salesReturnId).query(Long.class).optional().orElse(null);
        }
        long invoiceId = jdbc.sql("""
                INSERT INTO billing.invoice (invoice_number, invoice_type, customer_id, bill_to_site_id, billing_run_id,
                    original_invoice_id, sales_return_id, billing_period_start, billing_period_end, invoice_date, due_date,
                    currency_code, exchange_rate_to_jpy, subtotal_amount, tax_amount, total_amount)
                VALUES (:n, :type, :c, :bill, :run, :orig, :ret, :ps, :pe, :d, :due, :cur, :rate, 0, 0, 0)
                RETURNING invoice_id
                """)
            .param("n", number).param("type", type).param("c", customerId).param("bill", billTo).param("run", billingRunId)
            .param("orig", originalInvoice).param("ret", salesReturnId).param("ps", periodStart).param("pe", periodEnd)
            .param("d", invoiceDate).param("due", dueDate(c.term(), invoiceDate)).param("cur", c.currency()).param("rate", rate)
            .query(Long.class).single();

        jdbc.sql("""
                INSERT INTO billing.invoice_line (invoice_id, line_number, source_type, shipment_line_id, sales_return_line_id,
                    product_id, description, quantity, unit_price, line_amount, tax_category_code, tax_rate)
                SELECT :inv, row_number() OVER (ORDER BY src.sort1, src.sort2), src.source_type, src.shipment_line_id,
                       src.sales_return_line_id, src.product_id, src.description, src.qty, src.price,
                       round(src.qty * src.price, :minor), src.tax_category_code, src.tax_rate
                FROM (
                    SELECT 'SHIPMENT' AS source_type, sl.shipment_line_id, NULL::bigint AS sales_return_line_id, sl.product_id,
                           p.name AS description, sl.quantity AS qty,
                           round(ol.unit_price * (1 - ol.discount_rate), 4) AS price, ol.tax_category_code, ol.tax_rate,
                           s.ship_date AS sort1, sl.shipment_line_id AS sort2
                    FROM fulfillment.shipment_line sl
                    JOIN fulfillment.shipment s ON s.shipment_id = sl.shipment_id
                    JOIN sales.sales_order_line ol ON ol.sales_order_line_id = sl.sales_order_line_id
                    JOIN mdm.product p ON p.product_id = sl.product_id
                    WHERE sl.shipment_line_id = ANY(:sl)
                    UNION ALL
                    SELECT 'RETURN', NULL, rl.sales_return_line_id, sl.product_id, '返品 ' || p.name, -rl.quantity,
                           round(ol.unit_price * (1 - ol.discount_rate), 4), ol.tax_category_code, ol.tax_rate,
                           r.received_date, rl.sales_return_line_id
                    FROM fulfillment.sales_return_line rl
                    JOIN fulfillment.sales_return r ON r.sales_return_id = rl.sales_return_id
                    JOIN fulfillment.shipment_line sl ON sl.shipment_line_id = rl.shipment_line_id
                    JOIN sales.sales_order_line ol ON ol.sales_order_line_id = sl.sales_order_line_id
                    JOIN mdm.product p ON p.product_id = sl.product_id
                    WHERE rl.sales_return_line_id = ANY(:rl)
                ) src
                """)
            .param("inv", invoiceId).param("minor", minor)
            .param("sl", shipmentLineIds.toArray(Long[]::new)).param("rl", returnLineIds.toArray(Long[]::new))
            .update();

        jdbc.sql("""
                INSERT INTO billing.invoice_tax_summary (invoice_id, tax_category_code, tax_rate, taxable_amount, tax_amount)
                SELECT :inv, tax_category_code, tax_rate, sum(line_amount), trunc(sum(line_amount) * tax_rate, :minor)
                FROM billing.invoice_line WHERE invoice_id = :inv GROUP BY tax_category_code, tax_rate
                """).param("inv", invoiceId).param("minor", minor).update();

        // 鏡: balance brought forward, for periodic invoices only
        BigDecimal previous = null, received = null, carried = null;
        if (billingRunId != null && type.equals("INVOICE")) {
            record Prev(BigDecimal total, LocalDate end) {}
            Prev prev = jdbc.sql("""
                    SELECT total_amount, billing_period_end FROM billing.invoice
                    WHERE customer_id = :c AND invoice_type = 'INVOICE' AND billing_run_id IS NOT NULL
                      AND status = 'ISSUED' AND invoice_id <> :inv
                    ORDER BY billing_period_end DESC LIMIT 1
                    """).param("c", customerId).param("inv", invoiceId)
                .query((rs, i) -> new Prev(rs.getBigDecimal(1), rs.getObject(2, LocalDate.class))).optional()
                .orElse(new Prev(BigDecimal.ZERO, null));
            previous = prev.total();
            received = jdbc.sql("""
                    SELECT COALESCE(sum(a.applied_amount), 0) FROM ar.receipt_application a
                    JOIN billing.invoice i ON i.invoice_id = a.invoice_id
                    WHERE i.customer_id = :c AND a.application_type = 'INVOICE'
                      AND (CAST(:from AS date) IS NULL OR a.applied_date > CAST(:from AS date)) AND a.applied_date <= :to
                    """).param("c", customerId).param("from", prev.end()).param("to", periodEnd)
                .query(BigDecimal.class).single();
            carried = previous.subtract(received);
        }

        Issued issued = jdbc.sql("""
                WITH t AS (SELECT sum(taxable_amount) AS sub, sum(tax_amount) AS tax
                           FROM billing.invoice_tax_summary WHERE invoice_id = :inv)
                UPDATE billing.invoice i SET subtotal_amount = t.sub, tax_amount = t.tax, total_amount = t.sub + t.tax,
                    previous_billed_amount = :prev, received_amount = :recv, carried_forward_amount = :carry,
                    status = 'ISSUED', issued_at = clock_timestamp()
                FROM t WHERE i.invoice_id = :inv
                RETURNING i.invoice_id, i.invoice_number, i.invoice_type, i.total_amount
                """)
            .param("inv", invoiceId).param("prev", previous).param("recv", received).param("carry", carried)
            .query((rs, i) -> new Issued(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4)))
            .single();

        outbox.publish("Invoice", number, type.equals("INVOICE") ? "InvoiceIssued" : "CreditMemoIssued", invoiceDate,
            Outbox.payload("invoiceNumber", number, "invoiceType", type, "customerCode", c.code(),
                "invoiceDate", invoiceDate, "dueDate", dueDate(c.term(), invoiceDate), "currencyCode", c.currency(),
                "totalAmount", Money.str(issued.total())));
        return issued;
    }

    /** SHIPPED orders whose every shipment line has been invoiced become CLOSED. */
    public void closeFullyInvoicedOrders(long customerId) {
        jdbc.sql("""
                UPDATE sales.sales_order o SET status = 'CLOSED'
                WHERE o.customer_id = :c AND o.status = 'SHIPPED'
                  AND NOT EXISTS (
                      SELECT 1 FROM fulfillment.shipment s
                      JOIN fulfillment.shipment_line sl ON sl.shipment_id = s.shipment_id
                      WHERE s.sales_order_id = o.sales_order_id AND s.status IN ('SHIPPED', 'DELIVERED')
                        AND NOT EXISTS (SELECT 1 FROM billing.invoice_line il
                                        JOIN billing.invoice i ON i.invoice_id = il.invoice_id AND i.status <> 'VOID'
                                        WHERE il.shipment_line_id = sl.shipment_line_id))
                """).param("c", customerId).update();
    }
}
