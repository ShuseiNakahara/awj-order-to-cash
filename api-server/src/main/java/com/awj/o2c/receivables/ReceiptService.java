package com.awj.o2c.receivables;

import com.awj.o2c.billing.InvoiceHeaderEntity;
import com.awj.o2c.billing.InvoiceRepository;
import com.awj.o2c.common.*;
import com.awj.o2c.sales.CustomerEntity;
import com.awj.o2c.sales.CustomerService;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class ReceiptService {

  /** この金額 (JPY 換算) を超える WRITE_OFF の消込には、finance.controller が必要である。 */
  static final BigDecimal WRITE_OFF_LIMIT_JPY = new BigDecimal("10000");

  public record ReceiptInput(
      @NotNull LocalDate receiptDate,
      @NotBlank @Pattern(regexp = "BANK_TRANSFER|ELECTRONIC_RECORD|CHECK|OFFSET")
          String paymentMethod,
      @NotBlank String bankAccountCode,
      String bankStatementRef,
      @NotBlank String payerName,
      @NotBlank String currencyCode,
      @NotBlank String amount) {}

  public record ApplicationInput(
      String invoiceNumber,
      @NotBlank @Pattern(regexp = "INVOICE|CREDIT_MEMO|BANK_FEE|WRITE_OFF|ON_ACCOUNT|SUSPENSE")
          String applicationType,
      String appliedAmount,
      @NotNull LocalDate appliedDate,
      Long reversesApplicationId) {}

  public record ApplyInput(@NotEmpty List<@Valid ApplicationInput> applications) {}

  public record IdentifyInput(@NotBlank String accountNumber, Boolean registerPayerAlias) {}

  public record Application(
      long applicationId,
      String invoiceNumber,
      String applicationType,
      String appliedAmount,
      LocalDate appliedDate,
      Long reversesApplicationId,
      OffsetDateTime createdAt,
      String createdBy) {}

  public record Receipt(
      String receiptNumber,
      LocalDate receiptDate,
      String paymentMethod,
      String bankAccountCode,
      String bankStatementRef,
      String payerName,
      String accountNumber,
      String currencyCode,
      String amount,
      String unappliedAmount,
      String status,
      List<Application> applications,
      @JsonUnwrapped Audit audit) {}

  public record OpenItem(
      String invoiceNumber,
      String invoiceType,
      String accountNumber,
      LocalDate invoiceDate,
      LocalDate dueDate,
      String currencyCode,
      String totalDue,
      String openAmount,
      int daysPastDue) {}

  /** 入金額を充当する種別。BANK_FEE と WRITE_OFF は、入金を伴わずに請求残を減らす。 */
  private static final Set<String> CASH_TYPES =
      Set.of("INVOICE", "CREDIT_MEMO", "ON_ACCOUNT", "SUSPENSE");

  private static final String SELECT =
      """
      SELECT r.receipt_number
      FROM ar.receipt r LEFT JOIN sales.customer c ON c.customer_id = r.customer_id
      """;

  private final JdbcClient jdbc;
  private final EntityManager em;
  private final ReceiptRepository receipts;
  private final InvoiceRepository invoices;
  private final Tx tx;
  private final DataScope scope;
  private final Outbox outbox;
  private final CustomerService customers;

  public ReceiptService(
      JdbcClient jdbc,
      EntityManager em,
      ReceiptRepository receipts,
      InvoiceRepository invoices,
      Tx tx,
      DataScope scope,
      Outbox outbox,
      CustomerService customers) {
    this.jdbc = jdbc;
    this.em = em;
    this.receipts = receipts;
    this.invoices = invoices;
    this.tx = tx;
    this.scope = scope;
    this.outbox = outbox;
    this.customers = customers;
  }

  private static Receipt receipt(ReceiptEntity r, List<ReceiptApplicationEntity> applications) {
    BigDecimal cash =
        applications.stream()
            .filter(a -> CASH_TYPES.contains(a.applicationType))
            .map(a -> a.appliedAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    return new Receipt(
        r.receiptNumber,
        r.receiptDate,
        r.paymentMethod,
        r.bankAccountCode,
        r.bankStatementRef,
        r.payerName,
        r.customer == null ? null : r.customer.accountNumber(),
        r.currencyCode,
        Money.str(r.amount),
        Money.str(r.amount.subtract(cash)),
        r.status,
        applications.stream().map(ReceiptService::application).toList(),
        r.audit());
  }

  private static Application application(ReceiptApplicationEntity a) {
    return new Application(
        a.id,
        a.invoice == null ? null : a.invoice.invoiceNumber(),
        a.applicationType,
        Money.str(a.appliedAmount),
        a.appliedDate,
        a.reversesApplication == null ? null : a.reversesApplication.getId(),
        a.createdAt,
        a.createdBy);
  }

  private List<Receipt> withApplications(List<ReceiptEntity> rows) {
    if (rows.isEmpty()) return List.of();
    Map<Long, List<ReceiptApplicationEntity>> applications =
        receipts.findApplications(rows.stream().map(r -> r.id).toList()).stream()
            .collect(Collectors.groupingBy(a -> a.receipt.getId()));
    return rows.stream().map(r -> receipt(r, applications.getOrDefault(r.id, List.of()))).toList();
  }

  private void assertVisible(ReceiptEntity r) {
    List<Long> visible = scope.territories();
    if (visible != null
        && (r.customer == null || !visible.contains(r.customer.territory().getId()))) {
      throw ApiException.notFound("Receipt", r.receiptNumber);
    }
  }

  private ReceiptEntity lock(String number) {
    return receipts
        .findForUpdateByReceiptNumber(number)
        .orElseThrow(() -> ApiException.notFound("Receipt", number));
  }

  private Receipt load(String number, boolean checkScope) {
    tx.sync();
    ReceiptEntity r =
        receipts
            .findByReceiptNumber(number)
            .orElseThrow(() -> ApiException.notFound("Receipt", number));
    if (checkScope) assertVisible(r);
    return withApplications(List.of(r)).getFirst();
  }

  public Receipt get(String number) {
    return tx.read(() -> load(number, true));
  }

  public Page<Receipt> list(OffsetDateTime since, String cursor, Integer limitParam) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<String> keys =
          jdbc.sql(
                  SELECT
                      + "WHERE"
                      + Cursor.where("r", "receipt_number")
                      + """
                      AND\
                      """
                      + DataScope.predicate("c.territory_id", visible)
                      + """
                      ORDER BY r.updated_at, r.receipt_number LIMIT :lim
                      """)
              .params(Cursor.params(since, c))
              .param("scopeTerritories", DataScope.array(visible))
              .param("lim", limit + 1)
              .query(String.class)
              .list();
      return Page.of(
          withApplications(
              keys.stream().map(k -> receipts.findByReceiptNumber(k).orElseThrow()).toList()),
          limit,
          r -> r.audit().updatedAt(),
          Receipt::receiptNumber);
    });
  }

  // ------------------------------------------------------------------ 作成

  public Receipt create(ReceiptInput in) {
    BigDecimal amount = Money.required("amount", in.amount());
    if (amount.signum() <= 0) throw ApiException.badRequest("amount must be positive");
    List<CustomerEntity> matches =
        receipts.findPayers(PayerNames.normalize(in.payerName()), in.currencyCode());
    String number = Refs.nextNumber(jdbc, "RC", in.receiptDate(), "ar.receipt_number_seq");
    ReceiptEntity created = new ReceiptEntity();
    created.receiptNumber = number;
    created.receiptDate = in.receiptDate();
    created.paymentMethod = in.paymentMethod();
    created.bankAccountCode = in.bankAccountCode();
    created.bankStatementRef = in.bankStatementRef();
    created.payerName = in.payerName();
    created.customer = matches.size() == 1 ? matches.getFirst() : null;
    created.currencyCode = in.currencyCode();
    created.amount = amount;
    created.status = created.customer == null ? "UNIDENTIFIED" : "UNAPPLIED";
    em.persist(created);
    Receipt r = load(number, false);
    outbox.publish("Receipt", number, "ReceiptRegistered", in.receiptDate(), r);
    return r;
  }

  public Receipt identify(String number, int expectedVersion, IdentifyInput in) {
    return tx.run(() -> {
      ReceiptEntity locked = lock(number);
      ETags.check(expectedVersion, locked.audit().rowVersion(), "Receipt");
      if (!locked.status.equals("UNIDENTIFIED"))
        throw ApiException.invalidState("Receipt is already identified");
      locked.customer =
          receipts
              .findCustomer(in.accountNumber(), locked.currencyCode)
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference",
                      "No customer '"
                          + in.accountNumber()
                          + "' with currency "
                          + locked.currencyCode));
      locked.status = "UNAPPLIED";
      if (Boolean.TRUE.equals(in.registerPayerAlias())) {
        customers.addAlias(locked.customer.getId(), locked.payerName);
      }
      Receipt r = load(number, true);
      outbox.publish("Receipt", number, "ReceiptIdentified", null, r);
      return r;
    });
  }

  // ------------------------------------------------------------------ 消込

  public Receipt apply(String number, ApplyInput in) {
    CurrentPrincipal p = CurrentPrincipal.get();
    ReceiptEntity locked = lock(number);
    assertVisible(locked);
    if (locked.status.equals("UNIDENTIFIED")) {
      throw ApiException.invalidState("Identify the customer before applying the receipt");
    }
    List<Long> created = new ArrayList<>();
    for (ApplicationInput a : in.applications()) {
      ReceiptApplicationEntity e =
          a.reversesApplicationId() == null ? settle(locked, a, p) : reverse(locked, a);
      e.receipt = locked;
      e.appliedDate = a.appliedDate();
      e.createdBy = p.name();
      em.persist(e);
      created.add(e.id);
    }
    BigDecimal cash = receipts.sumApplied(locked.id, CASH_TYPES);
    if (cash.compareTo(locked.amount) > 0) {
      throw ApiException.unprocessable(
          "over-application", "Applications exceed the receipt amount");
    }
    locked.status =
        cash.signum() == 0
            ? "UNAPPLIED"
            : cash.compareTo(locked.amount) == 0 ? "APPLIED" : "PARTIALLY_APPLIED";
    Receipt r = load(number, true);
    List<Application> newApps =
        r.applications().stream().filter(x -> created.contains(x.applicationId())).toList();
    outbox.publish(
        "Receipt",
        number,
        "ReceiptApplied",
        in.applications().getFirst().appliedDate(),
        Outbox.payload(
            "receiptNumber",
            number,
            "accountNumber",
            r.accountNumber(),
            "status",
            r.status(),
            "applications",
            newApps));
    return r;
  }

  /** 同じ入金の以前の消込を、符号を反転した金額の消込で取り消す。 */
  private ReceiptApplicationEntity reverse(ReceiptEntity receipt, ApplicationInput a) {
    ReceiptApplicationEntity o = em.find(ReceiptApplicationEntity.class, a.reversesApplicationId());
    if (o == null)
      throw ApiException.unprocessable(
          "unknown-reference", "Unknown application " + a.reversesApplicationId());
    if (!o.receipt.getId().equals(receipt.id))
      throw ApiException.unprocessable("reversal", "Application belongs to another receipt");
    if (o.reversesApplication != null || receipts.isReversed(o.id)) {
      throw ApiException.unprocessable(
          "reversal", "Application is already reversed or is itself a reversal");
    }
    ReceiptApplicationEntity e = new ReceiptApplicationEntity();
    e.invoice = o.invoice;
    e.applicationType = o.applicationType;
    e.appliedAmount = o.appliedAmount.negate();
    e.reversesApplication = o;
    return e;
  }

  private ReceiptApplicationEntity settle(
      ReceiptEntity receipt, ApplicationInput a, CurrentPrincipal p) {
    BigDecimal amount = Money.required("appliedAmount", a.appliedAmount());
    if (amount.signum() <= 0) throw ApiException.badRequest("appliedAmount must be positive");
    ReceiptApplicationEntity e = new ReceiptApplicationEntity();
    e.applicationType = a.applicationType();
    if (!Set.of("ON_ACCOUNT", "SUSPENSE").contains(a.applicationType())) {
      if (a.invoiceNumber() == null)
        throw ApiException.badRequest(a.applicationType() + " requires invoiceNumber");
      InvoiceHeaderEntity inv =
          invoices
              .findForUpdateByInvoiceNumber(a.invoiceNumber())
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference", "Unknown invoiceNumber '" + a.invoiceNumber() + "'"));
      boolean creditMemo = a.applicationType().equals("CREDIT_MEMO");
      assertSettles(receipt, inv, creditMemo);
      // 赤伝の請求残は負の値である。要求では、使用する金額を正の値で指定する
      BigDecimal open = invoices.findOpenAmount(inv.getId());
      if (creditMemo) open = open.negate();
      if (amount.compareTo(open) > 0) {
        throw ApiException.unprocessable(
            "over-application",
            (creditMemo ? "Credit memo " : "Invoice ")
                + a.invoiceNumber()
                + " has only "
                + open.toPlainString()
                + " open");
      }
      if (creditMemo) amount = amount.negate();
      if (a.applicationType().equals("WRITE_OFF")
          && amount.multiply(inv.exchangeRateToJpy()).compareTo(WRITE_OFF_LIMIT_JPY) > 0
          && !p.hasAnyRole(Roles.FINANCE, Roles.ADMIN)) {
        throw ApiException.forbidden(
            "Write-offs above " + WRITE_OFF_LIMIT_JPY + " JPY require finance.controller");
      }
      e.invoice = inv;
    }
    e.appliedAmount = amount;
    return e;
  }

  private static void assertSettles(
      ReceiptEntity receipt, InvoiceHeaderEntity inv, boolean creditMemo) {
    if (!inv.customer().getId().equals(receipt.customer.getId())) {
      throw ApiException.unprocessable("customer-mismatch", "Invoice belongs to another customer");
    }
    if (!inv.status().equals("ISSUED")
        || !inv.invoiceType().equals(creditMemo ? "CREDIT_MEMO" : "INVOICE")) {
      throw ApiException.unprocessable(
          "not-applicable",
          creditMemo
              ? "CREDIT_MEMO applications settle issued credit memos only"
              : "Only issued invoices can be settled");
    }
    if (!inv.currencyCode().equals(receipt.currencyCode))
      throw ApiException.unprocessable("currency", "Currency mismatch");
  }

  // -------------------------------------------------------- 未消込の請求書

  public Map<String, Object> openItems(
      String accountNumber, LocalDate asOfParam, String cursor, Integer limitParam) {
    int limit = Cursor.limit(limitParam);
    LocalDate asOf = asOfParam == null ? BusinessCalendar.today() : asOfParam;
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<OpenItem> rows =
          jdbc.sql(
                  """
                  SELECT * FROM (
                      SELECT i.invoice_number, i.invoice_type, c.account_number, i.invoice_date, i.due_date, i.currency_code,
                             i.total_due,
                             i.total_due - COALESCE((SELECT sum(a.applied_amount) FROM ar.receipt_application a
                                                        WHERE a.invoice_id = i.invoice_id AND a.applied_date <= :asOf), 0) AS open_amount
                      FROM billing.invoice_header i JOIN sales.customer c ON c.customer_id = i.customer_id
                      WHERE i.status = 'ISSUED' AND i.invoice_date <= :asOf
                        AND (CAST(:cust AS text) IS NULL OR c.account_number = CAST(:cust AS text))
                        AND (CAST(:after AS text) IS NULL OR i.invoice_number > CAST(:after AS text))
                        AND\
                  """
                      + DataScope.predicate("c.territory_id", visible)
                      + """
                      ) x WHERE open_amount <> 0
                      ORDER BY invoice_number LIMIT :lim
                      """)
              .param("asOf", asOf)
              .param("cust", accountNumber)
              .param("after", cursor)
              .param("scopeTerritories", DataScope.array(visible))
              .param("lim", limit + 1)
              .query((rs, i) -> {
                LocalDate due = rs.getObject("due_date", LocalDate.class);
                return new OpenItem(
                    rs.getString("invoice_number"),
                    rs.getString("invoice_type"),
                    rs.getString("account_number"),
                    rs.getObject("invoice_date", LocalDate.class),
                    due,
                    rs.getString("currency_code").trim(),
                    Money.str(rs.getBigDecimal("total_due")),
                    Money.str(rs.getBigDecimal("open_amount")),
                    (int) Math.max(0, ChronoUnit.DAYS.between(due, asOf)));
              })
              .list();
      Map<String, Object> page = new LinkedHashMap<>();
      page.put("items", rows.size() > limit ? List.copyOf(rows.subList(0, limit)) : rows);
      page.put("nextCursor", rows.size() > limit ? rows.get(limit - 1).invoiceNumber() : null);
      return page;
    });
  }
}
