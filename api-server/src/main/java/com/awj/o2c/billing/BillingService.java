package com.awj.o2c.billing;

import com.awj.o2c.common.*;
import com.awj.o2c.sales.CustomerEntity;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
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
  private final EntityManager em;
  private final BillingRunRepository billingRuns;
  private final InvoiceRepository invoices;
  private final Tx tx;
  private final InvoiceBuilder builder;
  private final DataScope scope;
  private final Outbox outbox;

  public BillingService(
      JdbcClient jdbc,
      EntityManager em,
      BillingRunRepository billingRuns,
      InvoiceRepository invoices,
      Tx tx,
      InvoiceBuilder builder,
      DataScope scope,
      Outbox outbox) {
    this.jdbc = jdbc;
    this.em = em;
    this.billingRuns = billingRuns;
    this.invoices = invoices;
    this.tx = tx;
    this.builder = builder;
    this.scope = scope;
    this.outbox = outbox;
  }

  // --------------------------------------------------------- 請求処理の実行

  /**
   * 支払条件の締日が {@code closingDate} にあたる、すべての得意先の締め処理 (締日 31 は月末を表す)。 この版では 1 つのトランザクションで同期的に実行する。
   * 非同期での実行に変わってもクライアントが対応できるように、API は 202 を返す。
   */
  public BillingRun run(LocalDate closingDate) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('billing.billing_run'))").query().singleValue();
    String runNumber =
        "BR-"
            + closingDate.format(DateTimeFormatter.BASIC_ISO_DATE)
            + "-"
            + String.format(
                "%04d",
                jdbc.sql("SELECT nextval('billing.billing_run_number_seq')")
                    .query(Long.class)
                    .single());
    BillingRunEntity created = new BillingRunEntity();
    created.runNumber = runNumber;
    created.closingDate = closingDate;
    created.closingDay = closingDate.getDayOfMonth();
    em.persist(created);

    int count = 0;
    for (long customerId :
        billingRuns.findCustomerIds(closingDate.getDayOfMonth(), closingDate.lengthOfMonth())) {
      count += bill(customerId, created, closingDate);
      // 得意先が多い場合に、管理対象のエンティティが増え続けないようにする
      tx.sync();
    }
    billingRuns.complete(created.id, count);
    BillingRun run = loadRun(runNumber);
    outbox.publish("BillingRun", runNumber, "BillingRunCompleted", closingDate, run);
    return run;
  }

  /** 1 件の得意先を締め、発行した請求書と赤伝の件数を返す。 */
  private int bill(long customerId, BillingRunEntity run, LocalDate closingDate) {
    List<Long> shipmentLines = billingRuns.findUninvoicedShipmentLines(customerId, closingDate);
    List<Long> returnLines = billingRuns.findUncreditedReturnLines(customerId, closingDate);
    if (shipmentLines.isEmpty() && returnLines.isEmpty()) return 0;
    CustomerEntity customer = em.find(CustomerEntity.class, customerId);
    LocalDate start =
        billingRuns.findLastPeriodEnd(customerId).orElse(closingDate.minusMonths(1)).plusDays(1);
    int count = 0;
    if (!shipmentLines.isEmpty()) {
      builder.issue(
          "INVOICE",
          customer,
          run,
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
          customer,
          run,
          start,
          closingDate,
          closingDate,
          List.of(),
          returnLines,
          null);
      count++;
      billingRuns.closeReturns(returnLines);
    }
    invoices.closeFullyInvoicedOrders(customerId);
    return count;
  }

  private BillingRun loadRun(String runNumber) {
    tx.sync();
    return billingRuns
        .findByRunNumber(runNumber)
        .map(r ->
            new BillingRun(
                r.runNumber, r.closingDate, r.status, r.invoiceCount, r.startedAt, r.completedAt))
        .orElseThrow(() -> ApiException.notFound("Billing run", runNumber));
  }

  public BillingRun getRun(String runNumber) {
    return tx.read(() -> loadRun(runNumber));
  }

  // ----------------------------------------------------------------- 請求書

  private static final String SELECT =
      """
      SELECT i.invoice_number
      FROM billing.invoice_header i
      JOIN sales.customer c ON c.customer_id = i.customer_id
      """;

  private static Invoice invoice(
      InvoiceHeaderEntity i,
      String issuerRegistrationNumber,
      List<TaxSummary> taxSummary,
      List<InvoiceLine> lines) {
    return new Invoice(
        i.invoiceNumber,
        i.invoiceType,
        i.customer.accountNumber(),
        i.billingRun == null ? null : i.billingRun.runNumber(),
        i.originalInvoice == null ? null : i.originalInvoice.invoiceNumber(),
        i.billingPeriodStart,
        i.billingPeriodEnd,
        i.invoiceDate,
        i.dueDate,
        i.currencyCode,
        Money.str(i.exchangeRateToJpy),
        Money.str(i.subTotal),
        Money.str(i.taxAmt),
        Money.str(i.totalDue),
        Money.str(i.previousBilledAmount),
        Money.str(i.receivedAmount),
        Money.str(i.carriedForwardAmount),
        i.status,
        issuerRegistrationNumber,
        taxSummary,
        lines,
        i.audit());
  }

  private static TaxSummary taxSummary(InvoiceTaxSummaryEntity t) {
    return new TaxSummary(
        t.taxCategoryCode, Money.str(t.taxRate), Money.str(t.taxableAmount), Money.str(t.taxAmt));
  }

  private static InvoiceLine line(InvoiceDetailEntity d) {
    return new InvoiceLine(
        d.lineNumber,
        d.sourceType,
        d.shipmentDetail == null ? null : d.shipmentDetail.shipment().shipmentNumber(),
        d.salesReturnDetail == null ? null : d.salesReturnDetail.salesReturn().returnNumber(),
        d.product == null ? null : d.product.productNumber(),
        d.description,
        Money.str(d.quantity),
        Money.str(d.unitPrice),
        Money.str(d.lineTotal),
        Money.str(d.taxRate));
  }

  private List<Invoice> withDetails(List<InvoiceHeaderEntity> headers) {
    if (headers.isEmpty()) return List.of();
    List<Long> ids = headers.stream().map(i -> i.id).toList();
    Map<Long, List<TaxSummary>> taxSummaries =
        invoices.findTaxSummaries(ids).stream()
            .collect(
                Collectors.groupingBy(
                    t -> t.invoice.getId(),
                    Collectors.mapping(BillingService::taxSummary, Collectors.toList())));
    Map<Long, List<InvoiceLine>> lines =
        invoices.findLines(ids).stream()
            .collect(
                Collectors.groupingBy(
                    d -> d.invoice.getId(),
                    Collectors.mapping(BillingService::line, Collectors.toList())));
    String registrationNumber =
        em.createQuery("select c.invoiceRegistrationNumber from CompanyEntity c", String.class)
            .setMaxResults(1)
            .getSingleResultOrNull();
    return headers.stream()
        .map(i ->
            invoice(
                i,
                registrationNumber,
                taxSummaries.getOrDefault(i.id, List.of()),
                lines.getOrDefault(i.id, List.of())))
        .toList();
  }

  public Invoice get(String invoiceNumber) {
    return tx.read(() -> {
      InvoiceHeaderEntity i =
          invoices
              .findByInvoiceNumber(invoiceNumber)
              .orElseThrow(() -> ApiException.notFound("Invoice", invoiceNumber));
      scope.assertVisible(i.customer.territory().getId(), "Invoice", invoiceNumber);
      return withDetails(List.of(i)).getFirst();
    });
  }

  public Page<Invoice> list(
      OffsetDateTime since, String cursor, Integer limitParam, String accountNumber) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<String> keys =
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
              .query(String.class)
              .list();
      return Page.of(
          withDetails(
              keys.stream().map(k -> invoices.findByInvoiceNumber(k).orElseThrow()).toList()),
          limit,
          i -> i.audit().updatedAt(),
          Invoice::invoiceNumber);
    });
  }
}
