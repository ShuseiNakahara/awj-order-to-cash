package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.InvoiceBuilder;
import com.awj.o2c.billing.InvoiceNumberOf;
import com.awj.o2c.billing.InvoiceRepository;
import com.awj.o2c.common.*;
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
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class SalesReturnService {

  public record ReturnLineInput(@NotNull Integer shipmentLineNumber, @NotBlank String quantity) {}

  public record SalesReturnInput(
      @NotBlank String shipmentNumber,
      @NotBlank @Pattern(regexp = "DEFECTIVE|DAMAGED_IN_TRANSIT|WRONG_ITEM|EXCESS_STOCK|OTHER")
          String reasonCode,
      @NotNull LocalDate requestedDate,
      @NotEmpty List<@Valid ReturnLineInput> lines) {}

  public record ReceiveInput(
      @NotNull LocalDate receivedDate,
      @Pattern(regexp = "RESTOCK|SCRAP|RETURN_TO_VENDOR") String disposition) {}

  public record ReturnLine(
      int lineNumber,
      int shipmentLineNumber,
      String productNumber,
      String quantity,
      String disposition) {}

  public record SalesReturn(
      String returnNumber,
      String accountNumber,
      String shipmentNumber,
      String salesOrderNumber,
      String reasonCode,
      String status,
      LocalDate requestedDate,
      LocalDate receivedDate,
      String creditMemoNumber,
      List<ReturnLine> lines,
      @JsonUnwrapped Audit audit) {}

  private static final String SELECT =
      """
      SELECT r.return_number
      FROM fulfillment.sales_return_header r
      JOIN sales.customer c ON c.customer_id = r.customer_id
      """;

  private final JdbcClient jdbc;
  private final EntityManager em;
  private final SalesReturnRepository returns;
  private final ShipmentRepository shipments;
  private final InvoiceRepository invoices;
  private final InvoiceBuilder invoiceBuilder;
  private final Tx tx;
  private final DataScope scope;
  private final Outbox outbox;

  public SalesReturnService(
      JdbcClient jdbc,
      EntityManager em,
      SalesReturnRepository returns,
      ShipmentRepository shipments,
      InvoiceRepository invoices,
      InvoiceBuilder invoiceBuilder,
      Tx tx,
      DataScope scope,
      Outbox outbox) {
    this.jdbc = jdbc;
    this.em = em;
    this.returns = returns;
    this.shipments = shipments;
    this.invoices = invoices;
    this.invoiceBuilder = invoiceBuilder;
    this.tx = tx;
    this.scope = scope;
    this.outbox = outbox;
  }

  private static SalesReturn salesReturn(
      SalesReturnHeaderEntity r, String creditMemoNumber, List<ReturnLine> lines) {
    return new SalesReturn(
        r.returnNumber,
        r.customer.accountNumber(),
        r.shipment.shipmentNumber(),
        r.shipment.salesOrder().salesOrderNumber(),
        r.reasonCode,
        r.status,
        r.requestedDate,
        r.receivedDate,
        creditMemoNumber,
        lines,
        r.audit());
  }

  private static ReturnLine line(SalesReturnDetailEntity l) {
    return new ReturnLine(
        l.lineNumber,
        l.shipmentDetail.lineNumber(),
        l.shipmentDetail.product().productNumber(),
        Money.str(l.quantity),
        l.disposition);
  }

  private List<SalesReturn> withLines(List<SalesReturnHeaderEntity> headers) {
    if (headers.isEmpty()) return List.of();
    List<Long> ids = headers.stream().map(r -> r.id).toList();
    Map<Long, String> creditMemos = InvoiceNumberOf.byId(invoices.findNumbersBySalesReturn(ids));
    Map<Long, List<ReturnLine>> lines =
        returns.findLines(ids).stream()
            .collect(
                Collectors.groupingBy(
                    l -> l.salesReturn.getId(),
                    Collectors.mapping(SalesReturnService::line, Collectors.toList())));
    return headers.stream()
        .map(r -> salesReturn(r, creditMemos.get(r.id), lines.getOrDefault(r.id, List.of())))
        .toList();
  }

  private SalesReturnHeaderEntity visible(Optional<SalesReturnHeaderEntity> found, String number) {
    SalesReturnHeaderEntity r =
        found.orElseThrow(() -> ApiException.notFound("Sales return", number));
    scope.assertVisible(r.customer.territory().getId(), "Sales return", number);
    return r;
  }

  /** 行ロックを取得し、まだ受け取っていない返品を返す。 */
  private SalesReturnHeaderEntity lockRequested(String number, int expectedVersion) {
    SalesReturnHeaderEntity r = visible(returns.findForUpdateByReturnNumber(number), number);
    ETags.check(expectedVersion, r.audit().rowVersion(), "Sales return");
    if (!r.status.equals("REQUESTED")) throw ApiException.invalidState("Return is " + r.status);
    return r;
  }

  private SalesReturn load(String number) {
    tx.sync();
    return withLines(List.of(visible(returns.findByReturnNumber(number), number))).getFirst();
  }

  public SalesReturn get(String number) {
    return tx.read(() -> load(number));
  }

  public Page<SalesReturn> list(OffsetDateTime since, String cursor, Integer limitParam) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<String> keys =
          jdbc.sql(
                  SELECT
                      + "WHERE"
                      + Cursor.where("r", "return_number")
                      + """
                      AND\
                      """
                      + DataScope.predicate("c.territory_id", visible)
                      + """
                      ORDER BY r.updated_at, r.return_number LIMIT :lim
                      """)
              .params(Cursor.params(since, c))
              .param("scopeTerritories", DataScope.array(visible))
              .param("lim", limit + 1)
              .query(String.class)
              .list();
      return Page.of(
          withLines(keys.stream().map(k -> returns.findByReturnNumber(k).orElseThrow()).toList()),
          limit,
          r -> r.audit().updatedAt(),
          SalesReturn::returnNumber);
    });
  }

  public SalesReturn create(SalesReturnInput in) {
    ShipmentHeaderEntity ship =
        shipments
            .findForUpdateByShipmentNumber(in.shipmentNumber())
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "unknown-reference", "Unknown shipmentNumber '" + in.shipmentNumber() + "'"));
    scope.assertVisible(ship.salesOrder.territory().getId(), "Shipment", in.shipmentNumber());
    if (!Set.of("SHIPPED", "DELIVERED").contains(ship.status)) {
      throw ApiException.invalidState("Only shipped goods can be returned");
    }
    if (in.requestedDate().isBefore(ship.shipDate)) {
      throw ApiException.unprocessable("dates", "requestedDate is before the ship date");
    }
    String number =
        Refs.nextNumber(jdbc, "RT", in.requestedDate(), "fulfillment.sales_return_number_seq");
    SalesReturnHeaderEntity created = new SalesReturnHeaderEntity();
    created.returnNumber = number;
    created.customer = ship.salesOrder.customer();
    created.shipment = ship;
    created.reasonCode = in.reasonCode();
    created.requestedDate = in.requestedDate();
    em.persist(created);
    int lineNo = 0;
    for (ReturnLineInput li : in.lines()) {
      BigDecimal qty = Money.required("quantity", li.quantity());
      if (qty.signum() <= 0) throw ApiException.badRequest("quantity must be positive");
      ShipmentDetailEntity sl =
          shipments
              .findLine(ship.id, li.shipmentLineNumber())
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference",
                      "Unknown shipmentLineNumber " + li.shipmentLineNumber()));
      BigDecimal returnable = sl.quantity.subtract(returns.sumReturnedQty(sl.id));
      if (qty.compareTo(returnable) > 0) {
        throw ApiException.unprocessable(
            "over-return",
            "Line "
                + li.shipmentLineNumber()
                + ": only "
                + returnable.stripTrailingZeros().toPlainString()
                + " can be returned");
      }
      SalesReturnDetailEntity line = new SalesReturnDetailEntity();
      line.salesReturn = created;
      line.lineNumber = ++lineNo;
      line.shipmentDetail = sl;
      line.quantity = qty;
      em.persist(line);
    }
    SalesReturn r = load(number);
    outbox.publish("SalesReturn", number, "SalesReturnRequested", in.requestedDate(), r);
    return r;
  }

  public SalesReturn receive(String number, int expectedVersion, ReceiveInput in) {
    return tx.run(() -> {
      SalesReturnHeaderEntity r = lockRequested(number, expectedVersion);
      if (in.receivedDate().isBefore(r.requestedDate)) {
        throw ApiException.unprocessable("dates", "receivedDate is before requestedDate");
      }
      r.status = "RECEIVED";
      r.receivedDate = in.receivedDate();
      returns.setDisposition(r.id, in.disposition() == null ? "RESTOCK" : in.disposition());
      if (r.customer.paymentTerm().isPerShipment()) {
        invoiceBuilder.issue(
            "CREDIT_MEMO",
            r.customer.getId(),
            null,
            null,
            null,
            in.receivedDate(),
            List.of(),
            returns.findLines(List.of(r.id)).stream().map(l -> l.id).toList(),
            r.id);
        r.status = "CLOSED";
      }
      SalesReturn received = load(number);
      outbox.publish("SalesReturn", number, "SalesReturnReceived", in.receivedDate(), received);
      return received;
    });
  }

  public SalesReturn reject(String number, int expectedVersion) {
    return tx.run(() -> {
      lockRequested(number, expectedVersion).status = "REJECTED";
      SalesReturn r = load(number);
      outbox.publish("SalesReturn", number, "SalesReturnRejected", null, r);
      return r;
    });
  }
}
