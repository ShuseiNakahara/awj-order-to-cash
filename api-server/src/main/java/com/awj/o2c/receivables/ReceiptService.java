package com.awj.o2c.receivables;

import com.awj.o2c.common.*;
import com.awj.o2c.sales.CustomerService;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class ReceiptService {

  /** Write-offs above this amount (JPY equivalent) need finance.controller. */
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
      @NotBlank @Pattern(regexp = "INVOICE|CREDIT_MEMO|BANK_FEE|WRITE_OFF|ON_ACCOUNT")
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

  private record Head(
      long id,
      Long customerId,
      Long territoryId,
      String status,
      int rowVersion,
      BigDecimal amount,
      String currency,
      Receipt receipt) {}

  private static final String SELECT =
      """
      SELECT r.receipt_id, r.customer_id, c.territory_id, r.receipt_number, r.receipt_date, r.payment_method,
             r.bank_account_code, r.bank_statement_ref, r.payer_name, c.account_number, r.currency_code, r.amount,
             r.amount - COALESCE((SELECT sum(a.applied_amount) FROM ar.receipt_application a
                                  WHERE a.receipt_id = r.receipt_id AND a.application_type IN ('INVOICE', 'ON_ACCOUNT')), 0) AS unapplied,
             r.status, r.created_at, r.created_by, r.updated_at, r.updated_by, r.row_version
      FROM ar.receipt r LEFT JOIN sales.customer c ON c.customer_id = r.customer_id
      """;

  private final JdbcClient jdbc;
  private final Tx tx;
  private final DataScope scope;
  private final Outbox outbox;
  private final CustomerService customers;

  public ReceiptService(
      JdbcClient jdbc, Tx tx, DataScope scope, Outbox outbox, CustomerService customers) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.scope = scope;
    this.outbox = outbox;
    this.customers = customers;
  }

  private static Head head(ResultSet rs) throws SQLException {
    return new Head(
        rs.getLong("receipt_id"),
        (Long) rs.getObject("customer_id"),
        (Long) rs.getObject("territory_id"),
        rs.getString("status"),
        rs.getInt("row_version"),
        rs.getBigDecimal("amount"),
        rs.getString("currency_code").trim(),
        new Receipt(
            rs.getString("receipt_number"),
            rs.getObject("receipt_date", LocalDate.class),
            rs.getString("payment_method"),
            rs.getString("bank_account_code"),
            rs.getString("bank_statement_ref"),
            rs.getString("payer_name"),
            rs.getString("account_number"),
            rs.getString("currency_code").trim(),
            Money.str(rs.getBigDecimal("amount")),
            Money.str(rs.getBigDecimal("unapplied")),
            rs.getString("status"),
            new ArrayList<>(),
            Audit.from(rs)));
  }

  private List<Receipt> withApplications(List<Head> heads) {
    if (heads.isEmpty()) return List.of();
    Map<Long, Receipt> byId = new LinkedHashMap<>();
    heads.forEach(h -> byId.put(h.id(), h.receipt()));
    jdbc.sql(
            """
            SELECT a.receipt_id, a.receipt_application_id, i.invoice_number, a.application_type, a.applied_amount,
                   a.applied_date, a.reverses_application_id, a.created_at, a.created_by
            FROM ar.receipt_application a LEFT JOIN billing.invoice_header i ON i.invoice_id = a.invoice_id
            WHERE a.receipt_id = ANY(:ids) ORDER BY 1, 2
            """)
        .param("ids", heads.stream().map(Head::id).toArray(Long[]::new))
        .query(rs -> {
          byId.get(rs.getLong(1))
              .applications()
              .add(
                  new Application(
                      rs.getLong(2),
                      rs.getString(3),
                      rs.getString(4),
                      Money.str(rs.getBigDecimal(5)),
                      rs.getObject(6, LocalDate.class),
                      (Long) rs.getObject(7),
                      rs.getObject(8, OffsetDateTime.class),
                      rs.getString(9)));
        });
    return List.copyOf(byId.values());
  }

  private void assertVisible(Head h, String number) {
    List<Long> visible = scope.territories();
    if (visible != null && (h.territoryId() == null || !visible.contains(h.territoryId()))) {
      throw ApiException.notFound("Receipt", number);
    }
  }

  private Head head(String number, boolean lock) {
    Head h =
        jdbc.sql(SELECT + " WHERE r.receipt_number = :n" + (lock ? " FOR UPDATE OF r" : ""))
            .param("n", number)
            .query((rs, i) -> head(rs))
            .optional()
            .orElseThrow(() -> ApiException.notFound("Receipt", number));
    assertVisible(h, number);
    return h;
  }

  public Receipt load(String number) {
    return withApplications(List.of(head(number, false))).getFirst();
  }

  public Receipt get(String number) {
    return tx.read(() -> load(number));
  }

  public Page<Receipt> list(OffsetDateTime since, String cursor, Integer limitParam) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<Head> rows =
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
              .query((rs, i) -> head(rs))
              .list();
      return Page.of(
          withApplications(rows), limit, r -> r.audit().updatedAt(), Receipt::receiptNumber);
    });
  }

  // ---------------------------------------------------------------- create

  public Receipt create(ReceiptInput in) {
    BigDecimal amount = Money.required("amount", in.amount());
    if (amount.signum() <= 0) throw ApiException.badRequest("amount must be positive");
    List<Long> matches =
        jdbc.sql(
                """
                SELECT DISTINCT a.customer_id FROM ar.customer_payer_alias a
                JOIN sales.customer c ON c.customer_id = a.customer_id
                WHERE a.payer_name = :p AND c.currency_code = :cur
                """)
            .param("p", PayerNames.normalize(in.payerName()))
            .param("cur", in.currencyCode())
            .query(Long.class)
            .list();
    Long customer = matches.size() == 1 ? matches.getFirst() : null;
    String number = Refs.nextNumber(jdbc, "RC", in.receiptDate(), "ar.receipt_number_seq");
    jdbc.sql(
            """
            INSERT INTO ar.receipt (receipt_number, receipt_date, payment_method, bank_account_code, bank_statement_ref,
                payer_name, customer_id, currency_code, amount, status)
            VALUES (:n, :d, :m, :bank, :ref, :payer, :c, :cur, :amt, :status)
            """)
        .param("n", number)
        .param("d", in.receiptDate())
        .param("m", in.paymentMethod())
        .param("bank", in.bankAccountCode())
        .param("ref", in.bankStatementRef())
        .param("payer", in.payerName())
        .param("c", customer)
        .param("cur", in.currencyCode())
        .param("amt", amount)
        .param("status", customer == null ? "UNIDENTIFIED" : "UNAPPLIED")
        .update();
    Receipt r =
        withApplications(
                List.of(
                    jdbc.sql(SELECT + " WHERE r.receipt_number = :n")
                        .param("n", number)
                        .query((rs, i) -> head(rs))
                        .single()))
            .getFirst();
    outbox.publish("Receipt", number, "ReceiptRegistered", in.receiptDate(), r);
    return r;
  }

  public Receipt identify(String number, int expectedVersion, IdentifyInput in) {
    return tx.run(() -> {
      Head h =
          jdbc.sql(SELECT + " WHERE r.receipt_number = :n FOR UPDATE OF r")
              .param("n", number)
              .query((rs, i) -> head(rs))
              .optional()
              .orElseThrow(() -> ApiException.notFound("Receipt", number));
      ETags.check(expectedVersion, h.rowVersion(), "Receipt");
      if (!h.status().equals("UNIDENTIFIED"))
        throw ApiException.invalidState("Receipt is already identified");
      long customer =
          jdbc.sql(
                  "SELECT customer_id FROM sales.customer WHERE account_number = :c AND currency_code = :cur")
              .param("c", in.accountNumber())
              .param("cur", h.currency())
              .query(Long.class)
              .optional()
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference",
                      "No customer '" + in.accountNumber() + "' with currency " + h.currency()));
      jdbc.sql("UPDATE ar.receipt SET customer_id = :c, status = 'UNAPPLIED' WHERE receipt_id = :r")
          .param("c", customer)
          .param("r", h.id())
          .update();
      if (Boolean.TRUE.equals(in.registerPayerAlias())) {
        customers.addAlias(customer, h.receipt().payerName());
      }
      Receipt r = load(number);
      outbox.publish("Receipt", number, "ReceiptIdentified", null, r);
      return r;
    });
  }

  // ----------------------------------------------------------------- apply

  public Receipt apply(String number, ApplyInput in) {
    CurrentPrincipal p = CurrentPrincipal.get();
    Head h = head(number, true);
    if (h.status().equals("UNIDENTIFIED")) {
      throw ApiException.invalidState("Identify the customer before applying the receipt");
    }
    List<Long> created = new ArrayList<>();
    for (ApplicationInput a : in.applications()) {
      if (a.reversesApplicationId() != null) {
        record Orig(
            long receiptId,
            Long invoiceId,
            String type,
            BigDecimal amount,
            boolean reversed,
            Long reverses) {}
        Orig o =
            jdbc.sql(
                    """
                    SELECT receipt_id, invoice_id, application_type, applied_amount,
                           EXISTS (SELECT 1 FROM ar.receipt_application x WHERE x.reverses_application_id = a.receipt_application_id),
                           reverses_application_id
                    FROM ar.receipt_application a WHERE receipt_application_id = :id
                    """)
                .param("id", a.reversesApplicationId())
                .query((rs, i) ->
                    new Orig(
                        rs.getLong(1),
                        (Long) rs.getObject(2),
                        rs.getString(3),
                        rs.getBigDecimal(4),
                        rs.getBoolean(5),
                        (Long) rs.getObject(6)))
                .optional()
                .orElseThrow(() ->
                    ApiException.unprocessable(
                        "unknown-reference", "Unknown application " + a.reversesApplicationId()));
        if (o.receiptId() != h.id())
          throw ApiException.unprocessable("reversal", "Application belongs to another receipt");
        if (o.reversed() || o.reverses() != null) {
          throw ApiException.unprocessable(
              "reversal", "Application is already reversed or is itself a reversal");
        }
        created.add(
            insert(
                h.id(),
                o.invoiceId(),
                o.type(),
                o.amount().negate(),
                a.appliedDate(),
                a.reversesApplicationId(),
                p));
        continue;
      }
      BigDecimal amount = Money.required("appliedAmount", a.appliedAmount());
      if (amount.signum() <= 0) throw ApiException.badRequest("appliedAmount must be positive");
      Long invoiceId = null;
      if (!a.applicationType().equals("ON_ACCOUNT")) {
        if (a.invoiceNumber() == null)
          throw ApiException.badRequest(a.applicationType() + " requires invoiceNumber");
        record Inv(
            long id,
            long customerId,
            String type,
            String status,
            String currency,
            BigDecimal open,
            BigDecimal rate) {}
        Inv inv =
            jdbc.sql(
                    """
                    SELECT i.invoice_id, i.customer_id, i.invoice_type, i.status, i.currency_code,
                           i.total_due - COALESCE((SELECT sum(applied_amount) FROM ar.receipt_application
                                                      WHERE invoice_id = i.invoice_id), 0),
                           i.exchange_rate_to_jpy
                    FROM billing.invoice_header i WHERE i.invoice_number = :n FOR UPDATE
                    """)
                .param("n", a.invoiceNumber())
                .query((rs, i) ->
                    new Inv(
                        rs.getLong(1),
                        rs.getLong(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5).trim(),
                        rs.getBigDecimal(6),
                        rs.getBigDecimal(7)))
                .optional()
                .orElseThrow(() ->
                    ApiException.unprocessable(
                        "unknown-reference", "Unknown invoiceNumber '" + a.invoiceNumber() + "'"));
        if (inv.customerId() != h.customerId()) {
          throw ApiException.unprocessable(
              "customer-mismatch", "Invoice belongs to another customer");
        }
        boolean creditMemo = a.applicationType().equals("CREDIT_MEMO");
        if (!inv.status().equals("ISSUED")
            || !inv.type().equals(creditMemo ? "CREDIT_MEMO" : "INVOICE")) {
          throw ApiException.unprocessable(
              "not-applicable",
              creditMemo
                  ? "CREDIT_MEMO applications settle issued credit memos only"
                  : "Only issued invoices can be settled");
        }
        if (!inv.currency().equals(h.currency()))
          throw ApiException.unprocessable("currency", "Currency mismatch");
        // a credit memo's open amount is negative; the request states the credit used as a positive
        // amount
        BigDecimal open = creditMemo ? inv.open().negate() : inv.open();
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
            && amount.multiply(inv.rate()).compareTo(WRITE_OFF_LIMIT_JPY) > 0
            && !p.hasAnyRole(Roles.FINANCE, Roles.ADMIN)) {
          throw ApiException.forbidden(
              "Write-offs above " + WRITE_OFF_LIMIT_JPY + " JPY require finance.controller");
        }
        invoiceId = inv.id();
      }
      created.add(insert(h.id(), invoiceId, a.applicationType(), amount, a.appliedDate(), null, p));
    }
    BigDecimal cash =
        jdbc.sql(
                """
                SELECT COALESCE(sum(applied_amount), 0) FROM ar.receipt_application
                WHERE receipt_id = :r AND application_type IN ('INVOICE', 'CREDIT_MEMO', 'ON_ACCOUNT')
                """)
            .param("r", h.id())
            .query(BigDecimal.class)
            .single();
    if (cash.compareTo(h.amount()) > 0) {
      throw ApiException.unprocessable(
          "over-application", "Applications exceed the receipt amount");
    }
    String status =
        cash.signum() == 0
            ? "UNAPPLIED"
            : cash.compareTo(h.amount()) == 0 ? "APPLIED" : "PARTIALLY_APPLIED";
    jdbc.sql("UPDATE ar.receipt SET status = :s WHERE receipt_id = :r AND status <> :s")
        .param("s", status)
        .param("r", h.id())
        .update();
    Receipt r = load(number);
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

  private long insert(
      long receiptId,
      Long invoiceId,
      String type,
      BigDecimal amount,
      LocalDate date,
      Long reverses,
      CurrentPrincipal p) {
    return jdbc.sql(
            """
            INSERT INTO ar.receipt_application (receipt_id, invoice_id, application_type, applied_amount, applied_date,
                reverses_application_id, created_by)
            VALUES (:r, :i, :t, :a, :d, :rev, :by) RETURNING receipt_application_id
            """)
        .param("r", receiptId)
        .param("i", invoiceId)
        .param("t", type)
        .param("a", amount)
        .param("d", date)
        .param("rev", reverses)
        .param("by", p.name())
        .query(Long.class)
        .single();
  }

  // ------------------------------------------------------------ open items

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
