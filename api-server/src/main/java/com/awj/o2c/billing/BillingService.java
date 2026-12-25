package com.awj.o2c.billing;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class BillingService {

  public record BillingRun(
      String runNumber,
      LocalDate closingDate,
      String status,
      int invoiceCount,
      OffsetDateTime startedAt,
      OffsetDateTime completedAt) {}

  public record TaxSummary(
      String taxCategoryCode, String taxRate, String taxableAmount, String taxAmt) {}

  public record InvoiceLine(
      int lineNumber,
      String sourceType,
      String shipmentNumber,
      String returnNumber,
      String productNumber,
      String description,
      String quantity,
      String unitPrice,
      String lineTotal,
      String taxRate) {}

  public record Invoice(
      String invoiceNumber,
      String invoiceType,
      String accountNumber,
      String billingRunNumber,
      String originalInvoiceNumber,
      LocalDate billingPeriodStart,
      LocalDate billingPeriodEnd,
      LocalDate invoiceDate,
      LocalDate dueDate,
      String currencyCode,
      String exchangeRateToJpy,
      String subTotal,
      String taxAmt,
      String totalDue,
      String previousBilledAmount,
      String receivedAmount,
      String carriedForwardAmount,
      String status,
      String issuerRegistrationNumber,
      List<TaxSummary> taxSummary,
      List<InvoiceLine> lines,
      @JsonUnwrapped Audit audit) {}

  private final JdbcClient jdbc;
  private final Tx tx;
  private final InvoiceBuilder builder;
  private final DataScope scope;
  private final Outbox outbox;

  public BillingService(
      JdbcClient jdbc, Tx tx, InvoiceBuilder builder, DataScope scope, Outbox outbox) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.builder = builder;
    this.scope = scope;
    this.outbox = outbox;
  }

  // ------------------------------------------------------------ billing run

  /**
   * 締め処理 for every customer whose payment term closes on {@code closingDate} (closing day 31 =
   * month end). Runs synchronously in one transaction in this version; the API still answers 202 so
   * clients are ready for async runs.
   */
  public BillingRun run(LocalDate closingDate) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('billing.billing_run'))").query().singleValue();
    int lastDay = closingDate.lengthOfMonth();
    String runNumber =
        "BR-"
            + closingDate.format(DateTimeFormatter.BASIC_ISO_DATE)
            + "-"
            + String.format(
                "%04d",
                jdbc.sql("SELECT nextval('billing.billing_run_number_seq')")
                    .query(Long.class)
                    .single());
    long runId =
        jdbc.sql(
                """
                INSERT INTO billing.billing_run (run_number, closing_date, closing_day) VALUES (:n, :d, :day)
                RETURNING billing_run_id
                """)
            .param("n", runNumber)
            .param("d", closingDate)
            .param("day", closingDate.getDayOfMonth())
            .query(Long.class)
            .single();

    List<Long> customers =
        jdbc.sql(
                """
                SELECT c.customer_id FROM sales.customer c
                JOIN finance.payment_term t ON t.payment_term_code = c.payment_term_code
                WHERE t.billing_method = 'PERIODIC' AND least(t.closing_day, :last) = :day
                ORDER BY c.account_number
                """)
            .param("last", lastDay)
            .param("day", closingDate.getDayOfMonth())
            .query(Long.class)
            .list();

    int count = 0;
    for (long customerId : customers) {
      List<Long> shipmentLines =
          jdbc.sql(
                  """
                  SELECT sl.shipment_detail_id FROM fulfillment.shipment_detail sl
                  JOIN fulfillment.shipment_header s ON s.shipment_id = sl.shipment_id
                  JOIN sales.sales_order_header o ON o.sales_order_id = s.sales_order_id
                  WHERE o.customer_id = :c AND s.status IN ('SHIPPED', 'DELIVERED') AND s.posting_date <= :d
                    AND NOT EXISTS (SELECT 1 FROM billing.invoice_detail il
                                    JOIN billing.invoice_header i ON i.invoice_id = il.invoice_id AND i.status <> 'VOID'
                                    WHERE il.shipment_detail_id = sl.shipment_detail_id)
                  """)
              .param("c", customerId)
              .param("d", closingDate)
              .query(Long.class)
              .list();
      List<Long> returnLines =
          jdbc.sql(
                  """
                  SELECT rl.sales_return_detail_id FROM fulfillment.sales_return_detail rl
                  JOIN fulfillment.sales_return_header r ON r.sales_return_id = rl.sales_return_id
                  WHERE r.customer_id = :c AND r.status = 'RECEIVED' AND r.received_date <= :d
                    AND NOT EXISTS (SELECT 1 FROM billing.invoice_detail il
                                    JOIN billing.invoice_header i ON i.invoice_id = il.invoice_id AND i.status <> 'VOID'
                                    WHERE il.sales_return_detail_id = rl.sales_return_detail_id)
                  """)
              .param("c", customerId)
              .param("d", closingDate)
              .query(Long.class)
              .list();
      if (shipmentLines.isEmpty() && returnLines.isEmpty()) continue;
      LocalDate prevEnd =
          jdbc.sql(
                  """
                  SELECT max(billing_period_end) FROM billing.invoice_header
                  WHERE customer_id = :c AND billing_run_id IS NOT NULL AND status = 'ISSUED'
                  """)
              .param("c", customerId)
              .query(LocalDate.class)
              .optional()
              .orElse(null);
      LocalDate start =
          prevEnd != null ? prevEnd.plusDays(1) : closingDate.minusMonths(1).plusDays(1);
      if (!shipmentLines.isEmpty()) {
        builder.issue(
            "INVOICE",
            customerId,
            runId,
            start,
            closingDate,
            closingDate,
            shipmentLines,
            List.of(),
            null);
        count++;
      }
      if (!returnLines.isEmpty()) {
        builder.issue(
            "CREDIT_MEMO",
            customerId,
            runId,
            start,
            closingDate,
            closingDate,
            List.of(),
            returnLines,
            null);
        count++;
        jdbc.sql(
                """
                UPDATE fulfillment.sales_return_header r SET status = 'CLOSED'
                WHERE r.status = 'RECEIVED' AND EXISTS (SELECT 1 FROM fulfillment.sales_return_detail rl
                                                        WHERE rl.sales_return_id = r.sales_return_id
                                                          AND rl.sales_return_detail_id = ANY(:rl))
                """)
            .param("rl", returnLines.toArray(Long[]::new))
            .update();
      }
      builder.closeFullyInvoicedOrders(customerId);
    }
    jdbc.sql(
            """
            UPDATE billing.billing_run SET status = 'COMPLETED', invoice_count = :n, completed_at = clock_timestamp()
            WHERE billing_run_id = :id
            """)
        .param("n", count)
        .param("id", runId)
        .update();
    BillingRun run = getRun(runNumber);
    outbox.publish("BillingRun", runNumber, "BillingRunCompleted", closingDate, run);
    return run;
  }

  public BillingRun getRun(String runNumber) {
    return jdbc.sql(
            """
            SELECT run_number, closing_date, status, invoice_count, started_at, completed_at
            FROM billing.billing_run WHERE run_number = :n
            """)
        .param("n", runNumber)
        .query((rs, i) ->
            new BillingRun(
                rs.getString(1),
                rs.getObject(2, LocalDate.class),
                rs.getString(3),
                rs.getInt(4),
                rs.getObject(5, OffsetDateTime.class),
                rs.getObject(6, OffsetDateTime.class)))
        .optional()
        .orElseThrow(() -> ApiException.notFound("Billing run", runNumber));
  }

  // --------------------------------------------------------------- invoices

  private record Head(long id, Invoice invoice) {}

  private static final String SELECT =
      """
      SELECT i.invoice_id, i.invoice_number, i.invoice_type, c.account_number, r.run_number, oi.invoice_number AS orig,
             i.billing_period_start, i.billing_period_end, i.invoice_date, i.due_date, i.currency_code,
             i.exchange_rate_to_jpy, i.sub_total, i.tax_amt, i.total_due, i.previous_billed_amount,
             i.received_amount, i.carried_forward_amount, i.status,
             (SELECT invoice_registration_number FROM finance.company LIMIT 1) AS regno,
             i.created_at, i.created_by, i.updated_at, i.updated_by, i.row_version
      FROM billing.invoice_header i
      JOIN sales.customer c ON c.customer_id = i.customer_id
      LEFT JOIN billing.billing_run r ON r.billing_run_id = i.billing_run_id
      LEFT JOIN billing.invoice_header oi ON oi.invoice_id = i.original_invoice_id
      """;

  private static Head head(ResultSet rs) throws SQLException {
    return new Head(
        rs.getLong("invoice_id"),
        new Invoice(
            rs.getString("invoice_number"),
            rs.getString("invoice_type"),
            rs.getString("account_number"),
            rs.getString("run_number"),
            rs.getString("orig"),
            rs.getObject("billing_period_start", LocalDate.class),
            rs.getObject("billing_period_end", LocalDate.class),
            rs.getObject("invoice_date", LocalDate.class),
            rs.getObject("due_date", LocalDate.class),
            rs.getString("currency_code").trim(),
            Money.str(rs.getBigDecimal("exchange_rate_to_jpy")),
            Money.str(rs.getBigDecimal("sub_total")),
            Money.str(rs.getBigDecimal("tax_amt")),
            Money.str(rs.getBigDecimal("total_due")),
            Money.str(rs.getBigDecimal("previous_billed_amount")),
            Money.str(rs.getBigDecimal("received_amount")),
            Money.str(rs.getBigDecimal("carried_forward_amount")),
            rs.getString("status"),
            rs.getString("regno"),
            new ArrayList<>(),
            new ArrayList<>(),
            Audit.from(rs)));
  }

  private List<Invoice> withDetails(List<Head> heads) {
    if (heads.isEmpty()) return List.of();
    Long[] ids = heads.stream().map(Head::id).toArray(Long[]::new);
    Map<Long, Invoice> byId = new LinkedHashMap<>();
    heads.forEach(h -> byId.put(h.id(), h.invoice()));
    jdbc.sql(
            """
            SELECT invoice_id, tax_category_code, tax_rate, taxable_amount, tax_amt
            FROM billing.invoice_tax_summary WHERE invoice_id = ANY(:ids) ORDER BY 1, 2, 3
            """)
        .param("ids", ids)
        .query(rs -> {
          byId.get(rs.getLong(1))
              .taxSummary()
              .add(
                  new TaxSummary(
                      rs.getString(2),
                      Money.str(rs.getBigDecimal(3)),
                      Money.str(rs.getBigDecimal(4)),
                      Money.str(rs.getBigDecimal(5))));
        });
    jdbc.sql(
            """
            SELECT il.invoice_id, il.line_number, il.source_type, s.shipment_number, r.return_number, p.product_number,
                   il.description, il.quantity, il.unit_price, il.line_total, il.tax_rate
            FROM billing.invoice_detail il
            LEFT JOIN fulfillment.shipment_detail sl ON sl.shipment_detail_id = il.shipment_detail_id
            LEFT JOIN fulfillment.shipment_header s ON s.shipment_id = sl.shipment_id
            LEFT JOIN fulfillment.sales_return_detail rl ON rl.sales_return_detail_id = il.sales_return_detail_id
            LEFT JOIN fulfillment.sales_return_header r ON r.sales_return_id = rl.sales_return_id
            LEFT JOIN production.product p ON p.product_id = il.product_id
            WHERE il.invoice_id = ANY(:ids) ORDER BY 1, 2
            """)
        .param("ids", ids)
        .query(rs -> {
          byId.get(rs.getLong(1))
              .lines()
              .add(
                  new InvoiceLine(
                      rs.getInt(2),
                      rs.getString(3),
                      rs.getString(4),
                      rs.getString(5),
                      rs.getString(6),
                      rs.getString(7),
                      Money.str(rs.getBigDecimal(8)),
                      Money.str(rs.getBigDecimal(9)),
                      Money.str(rs.getBigDecimal(10)),
                      Money.str(rs.getBigDecimal(11))));
        });
    return List.copyOf(byId.values());
  }

  public Invoice get(String invoiceNumber) {
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      Head h =
          jdbc.sql(
                  SELECT
                      + " WHERE i.invoice_number = :n AND "
                      + DataScope.predicate("c.territory_id", visible))
              .param("n", invoiceNumber)
              .param("scopeTerritories", DataScope.array(visible))
              .query((rs, i) -> head(rs))
              .optional()
              .orElseThrow(() -> ApiException.notFound("Invoice", invoiceNumber));
      return withDetails(List.of(h)).getFirst();
    });
  }

  public Page<Invoice> list(
      OffsetDateTime since, String cursor, Integer limitParam, String accountNumber) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<Head> rows =
          jdbc.sql(
                  SELECT
                      + "WHERE"
                      + Cursor.where("i", "invoice_number")
                      + """
                      AND (CAST(:cust AS text) IS NULL OR c.account_number = CAST(:cust AS text))
                      AND\
                      """
                      + DataScope.predicate("c.territory_id", visible)
                      + """
                      ORDER BY i.updated_at, i.invoice_number LIMIT :lim
                      """)
              .params(Cursor.params(since, c))
              .param("cust", accountNumber)
              .param("scopeTerritories", DataScope.array(visible))
              .param("lim", limit + 1)
              .query((rs, i) -> head(rs))
              .list();
      return Page.of(withDetails(rows), limit, i -> i.audit().updatedAt(), Invoice::invoiceNumber);
    });
  }
}
