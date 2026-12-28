package com.awj.o2c.billing;

import com.awj.o2c.common.*;
import com.awj.o2c.fulfillment.SalesReturnHeaderEntity;
import com.awj.o2c.person.ContactPointRepository;
import com.awj.o2c.sales.CustomerEntity;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Limit;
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
  private final InvoiceRepository invoices;
  private final ContactPointRepository contactPoints;
  private final Outbox outbox;
  private final Refs refs;

  public InvoiceBuilder(
      JdbcClient jdbc,
      EntityManager em,
      InvoiceRepository invoices,
      ContactPointRepository contactPoints,
      Outbox outbox,
      Refs refs) {
    this.jdbc = jdbc;
    this.em = em;
    this.invoices = invoices;
    this.contactPoints = contactPoints;
    this.outbox = outbox;
    this.refs = refs;
  }

  /**
   * 指定された明細の請求書または赤伝を発行する。
   *
   * @param type INVOICE (出荷明細) または CREDIT_MEMO (返品明細)
   */
  public void issue(
      String type,
      CustomerEntity customer,
      BillingRunEntity billingRun,
      LocalDate periodStart,
      LocalDate periodEnd,
      LocalDate invoiceDate,
      List<Long> shipmentLineIds,
      List<Long> returnLineIds,
      SalesReturnHeaderEntity salesReturn) {
    int minor = BusinessCalendar.minorUnit(customer.currencyCode());
    Refs.CurrencyRate rate = refs.currencyRate(customer.currencyCode(), invoiceDate);
    InvoiceHeaderEntity invoice = new InvoiceHeaderEntity();
    invoice.invoiceNumber =
        Refs.nextNumber(
            jdbc, type.equals("INVOICE") ? "INV" : "CM", invoiceDate, "billing.invoice_number_seq");
    invoice.invoiceType = type;
    invoice.customer = customer;
    invoice.billToAddress =
        contactPoints
            .findAddressesOfType(customer.store().getId(), "Billing", null, Limit.of(1))
            .getFirst();
    invoice.billingRun = billingRun;
    if (salesReturn != null) {
      invoice.salesReturn = salesReturn;
      invoice.originalInvoice =
          invoices
              .findOriginalInvoiceId(salesReturn.getId())
              .map(id -> em.getReference(InvoiceHeaderEntity.class, id))
              .orElse(null);
    }
    invoice.billingPeriodStart = periodStart;
    invoice.billingPeriodEnd = periodEnd;
    invoice.invoiceDate = invoiceDate;
    invoice.dueDate = customer.paymentTerm().dueDate(invoiceDate);
    invoice.currencyCode = customer.currencyCode();
    invoice.currencyRate = rate.entity();
    invoice.exchangeRateToJpy = rate.toJpy();
    invoice.subTotal = BigDecimal.ZERO;
    invoice.taxAmt = BigDecimal.ZERO;
    invoice.totalDue = BigDecimal.ZERO;
    em.persist(invoice);
    // 以下の SQL が、この請求書と、出荷と返品の未反映の変更を読めるようにする
    em.flush();
    long invoiceId = invoice.id;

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
    if (billingRun != null && type.equals("INVOICE")) {
      InvoiceHeaderEntity last =
          invoices.findPeriodicInvoices(customer.getId(), Limit.of(1)).stream()
              .findFirst()
              .orElse(null);
      previous = last == null ? BigDecimal.ZERO : last.totalDue;
      received =
          invoices.sumReceived(
              customer.getId(), last == null ? null : last.billingPeriodEnd, periodEnd);
      carried = previous.subtract(received);
    }

    BigDecimal subTotal = BigDecimal.ZERO, taxAmt = BigDecimal.ZERO;
    for (InvoiceTaxSummaryEntity t : invoices.findTaxSummaries(List.of(invoiceId))) {
      subTotal = subTotal.add(t.taxableAmount);
      taxAmt = taxAmt.add(t.taxAmt);
    }
    BigDecimal totalDue = subTotal.add(taxAmt);
    invoices.issue(invoiceId, subTotal, taxAmt, totalDue, previous, received, carried);

    outbox.publish(
        "Invoice",
        invoice.invoiceNumber,
        type.equals("INVOICE") ? "InvoiceIssued" : "CreditMemoIssued",
        invoiceDate,
        Outbox.payload(
            "invoiceNumber",
            invoice.invoiceNumber,
            "invoiceType",
            type,
            "accountNumber",
            customer.accountNumber(),
            "invoiceDate",
            invoiceDate,
            "dueDate",
            invoice.dueDate,
            "currencyCode",
            invoice.currencyCode,
            "totalDue",
            Money.str(totalDue)));
  }
}
