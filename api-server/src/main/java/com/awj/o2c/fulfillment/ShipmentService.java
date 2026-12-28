package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.InvoiceBuilder;
import com.awj.o2c.billing.InvoiceNumberOf;
import com.awj.o2c.billing.InvoiceRepository;
import com.awj.o2c.common.*;
import com.awj.o2c.finance.FiscalPeriodRepository;
import com.awj.o2c.production.ProductEntity;
import com.awj.o2c.production.ProductRepository;
import com.awj.o2c.sales.CustomerEntity;
import com.awj.o2c.sales.SalesOrderDetailEntity;
import com.awj.o2c.sales.SalesOrderHeaderEntity;
import com.awj.o2c.sales.SalesOrderRepository;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class ShipmentService {

  public record ShipmentLineInput(@NotNull Integer orderLineNumber, @NotBlank String quantity) {}

  public record ShipmentInput(
      @NotBlank String salesOrderNumber,
      @NotBlank String locationCode,
      @NotNull LocalDate plannedShipDate,
      @NotEmpty List<@Valid ShipmentLineInput> lines) {}

  public record ShipInput(
      @NotNull LocalDate shipDate,
      OffsetDateTime pickedAt,
      OffsetDateTime shippedAt,
      String shipMethodCode,
      String trackingNumber) {}

  public record ShipmentLine(
      int lineNumber, int orderLineNumber, String productNumber, String quantity) {}

  public record Shipment(
      String shipmentNumber,
      String salesOrderNumber,
      String accountNumber,
      String locationCode,
      String status,
      LocalDate plannedShipDate,
      LocalDate shipDate,
      LocalDate postingDate,
      String shipMethodCode,
      String trackingNumber,
      OffsetDateTime pickedAt,
      OffsetDateTime shippedAt,
      OffsetDateTime deliveredAt,
      String invoiceNumber,
      List<ShipmentLine> lines,
      @JsonUnwrapped Audit audit) {}

  private static final String SELECT =
      """
      SELECT s.shipment_number
      FROM fulfillment.shipment_header s
      JOIN sales.sales_order_header o ON o.sales_order_id = s.sales_order_id
      """;

  private final JdbcClient jdbc;
  private final EntityManager em;
  private final ShipmentRepository shipments;
  private final SalesOrderRepository orders;
  private final ProductRepository products;
  private final FiscalPeriodRepository fiscalPeriods;
  private final InvoiceRepository invoices;
  private final InvoiceBuilder invoiceBuilder;
  private final Tx tx;
  private final Refs refs;
  private final DataScope scope;
  private final Outbox outbox;

  public ShipmentService(
      JdbcClient jdbc,
      EntityManager em,
      ShipmentRepository shipments,
      SalesOrderRepository orders,
      ProductRepository products,
      FiscalPeriodRepository fiscalPeriods,
      InvoiceRepository invoices,
      InvoiceBuilder invoiceBuilder,
      Tx tx,
      Refs refs,
      DataScope scope,
      Outbox outbox) {
    this.jdbc = jdbc;
    this.em = em;
    this.shipments = shipments;
    this.orders = orders;
    this.products = products;
    this.fiscalPeriods = fiscalPeriods;
    this.invoices = invoices;
    this.invoiceBuilder = invoiceBuilder;
    this.tx = tx;
    this.refs = refs;
    this.scope = scope;
    this.outbox = outbox;
  }

  private static Shipment shipment(
      ShipmentHeaderEntity s, String invoiceNumber, List<ShipmentLine> lines) {
    return new Shipment(
        s.shipmentNumber,
        s.salesOrder.salesOrderNumber(),
        s.salesOrder.customer().accountNumber(),
        s.location.locationCode(),
        s.status,
        s.plannedShipDate,
        s.shipDate,
        s.postingDate,
        s.shipMethod == null ? null : s.shipMethod.shipMethodCode(),
        s.trackingNumber,
        s.pickedAt,
        s.shippedAt,
        s.deliveredAt,
        invoiceNumber,
        lines,
        s.audit());
  }

  private static ShipmentLine line(ShipmentDetailEntity l) {
    return new ShipmentLine(
        l.lineNumber,
        l.salesOrderDetail.lineNumber(),
        l.product.productNumber(),
        Money.str(l.quantity));
  }

  private List<Shipment> withLines(List<ShipmentHeaderEntity> headers) {
    if (headers.isEmpty()) return List.of();
    List<Long> ids = headers.stream().map(s -> s.id).toList();
    Map<Long, String> invoiceNumbers = InvoiceNumberOf.byId(invoices.findNumbersByShipment(ids));
    Map<Long, List<ShipmentLine>> lines =
        shipments.findLines(ids).stream()
            .collect(
                Collectors.groupingBy(
                    l -> l.shipment.getId(),
                    Collectors.mapping(ShipmentService::line, Collectors.toList())));
    return headers.stream()
        .map(s -> shipment(s, invoiceNumbers.get(s.id), lines.getOrDefault(s.id, List.of())))
        .toList();
  }

  private ShipmentHeaderEntity visible(Optional<ShipmentHeaderEntity> found, String number) {
    ShipmentHeaderEntity s = found.orElseThrow(() -> ApiException.notFound("Shipment", number));
    scope.assertVisible(s.salesOrder.territory().getId(), "Shipment", number);
    return s;
  }

  private ShipmentHeaderEntity lock(String number, int expectedVersion) {
    ShipmentHeaderEntity s = visible(shipments.findForUpdateByShipmentNumber(number), number);
    ETags.check(expectedVersion, s.audit().rowVersion(), "Shipment");
    return s;
  }

  private Shipment load(String number) {
    tx.sync();
    return withLines(List.of(visible(shipments.findByShipmentNumber(number), number))).getFirst();
  }

  public Shipment get(String number) {
    return tx.read(() -> load(number));
  }

  public Page<Shipment> list(OffsetDateTime since, String cursor, Integer limitParam) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<String> keys =
          jdbc.sql(
                  SELECT
                      + "WHERE"
                      + Cursor.where("s", "shipment_number")
                      + """
                      AND\
                      """
                      + DataScope.predicate("o.territory_id", visible)
                      + """
                      ORDER BY s.updated_at, s.shipment_number LIMIT :lim
                      """)
              .params(Cursor.params(since, c))
              .param("scopeTerritories", DataScope.array(visible))
              .param("lim", limit + 1)
              .query(String.class)
              .list();
      return Page.of(
          withLines(
              keys.stream().map(k -> shipments.findByShipmentNumber(k).orElseThrow()).toList()),
          limit,
          s -> s.audit().updatedAt(),
          Shipment::shipmentNumber);
    });
  }

  // ------------------------------------------------------------------ 作成

  public Shipment create(ShipmentInput in) {
    SalesOrderHeaderEntity order =
        orders
            .findForUpdateBySalesOrderNumber(in.salesOrderNumber())
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "unknown-reference",
                    "Unknown salesOrderNumber '" + in.salesOrderNumber() + "'"));
    scope.assertVisible(order.territory().getId(), "Sales order", in.salesOrderNumber());
    if (!order.isShippable()) {
      throw ApiException.invalidState(
          "Order " + in.salesOrderNumber() + " is " + order.status() + " and cannot be shipped");
    }
    ShipmentHeaderEntity created = new ShipmentHeaderEntity();
    created.salesOrder = order;
    created.location = refs.location(in.locationCode());
    created.shipToAddress = order.shipToAddress();
    created.plannedShipDate = in.plannedShipDate();
    String number =
        Refs.nextNumber(jdbc, "SH", in.plannedShipDate(), "fulfillment.shipment_number_seq");
    created.shipmentNumber = number;
    em.persist(created);
    int lineNo = 0;
    Set<Integer> seen = new HashSet<>();
    for (ShipmentLineInput li : in.lines()) {
      if (!seen.add(li.orderLineNumber()))
        throw ApiException.badRequest("duplicate orderLineNumber " + li.orderLineNumber());
      BigDecimal qty = Money.required("quantity", li.quantity());
      if (qty.signum() <= 0) throw ApiException.badRequest("quantity must be positive");
      SalesOrderDetailEntity ol =
          orders
              .findLine(order.getId(), li.orderLineNumber())
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference", "Unknown orderLineNumber " + li.orderLineNumber()));
      BigDecimal remaining = ol.openQty().subtract(shipments.sumPlannedQty(ol.getId()));
      if (qty.compareTo(remaining) > 0) {
        throw ApiException.unprocessable(
            "over-shipment",
            "Line "
                + li.orderLineNumber()
                + ": quantity "
                + qty.toPlainString()
                + " exceeds open quantity "
                + remaining.stripTrailingZeros().toPlainString());
      }
      ShipmentDetailEntity line = new ShipmentDetailEntity();
      line.shipment = created;
      line.lineNumber = ++lineNo;
      line.salesOrderDetail = ol;
      line.product = ol.product();
      line.quantity = qty;
      line.standardCost = standardCost(ol.product(), in.plannedShipDate());
      em.persist(line);
    }
    Shipment s = load(number);
    outbox.publish("Shipment", number, "ShipmentPlanned", in.plannedShipDate(), s);
    return s;
  }

  private BigDecimal standardCost(ProductEntity product, LocalDate asOf) {
    return products.findStandardCost(product.getId(), asOf).orElseGet(product::standardCost);
  }

  /** 計上日。出荷日の会計期間が締められている場合は、次に開いている期間の初日とする。 */
  private LocalDate postingDate(LocalDate shipDate) {
    return fiscalPeriods
        .findByDate(shipDate)
        .flatMap(p -> p.isOpen() ? Optional.of(shipDate) : fiscalPeriods.findNextOpenDate(shipDate))
        .orElseThrow(() ->
            ApiException.unprocessable("no-open-period", "No open fiscal period for " + shipDate));
  }

  // ------------------------------------------------------------------ 操作

  public Shipment ship(String number, int expectedVersion, ShipInput in) {
    return tx.run(() -> {
      ShipmentHeaderEntity s = lock(number, expectedVersion);
      if (!s.isOpen()) throw ApiException.invalidState("Shipment is " + s.status);
      SalesOrderHeaderEntity o = s.salesOrder;
      // 出荷の取得時に読み込んだ受注は、行ロックを待つ間に変わることがあるため、ロックと同時に読み直す
      em.refresh(o, LockModeType.PESSIMISTIC_WRITE);
      if (!o.isShippable()) {
        throw ApiException.invalidState("Order is " + o.status() + "; goods issue is blocked");
      }
      if (in.shipDate().isBefore(o.orderDate()))
        throw ApiException.unprocessable("dates", "shipDate is before orderDate");
      LocalDate posting = postingDate(in.shipDate());
      OffsetDateTime shippedAt =
          in.shippedAt() != null ? in.shippedAt() : OffsetDateTime.now(BusinessCalendar.ZONE);
      OffsetDateTime pickedAt = in.pickedAt() != null ? in.pickedAt() : shippedAt;
      if (pickedAt.isAfter(shippedAt))
        throw ApiException.unprocessable("dates", "pickedAt is after shippedAt");
      shipments.updateStandardCosts(s.id, in.shipDate());
      s.status = "SHIPPED";
      s.shipDate = in.shipDate();
      s.postingDate = posting;
      if (s.pickedAt == null) s.pickedAt = pickedAt;
      s.shippedAt = shippedAt;
      s.shipMethod =
          refs.shipMethod(in.shipMethodCode() == null ? "CARRIER_A" : in.shipMethodCode());
      s.trackingNumber = in.trackingNumber();
      List<ShipmentDetailEntity> lines = shipments.findLines(List.of(s.id));
      lines.forEach(l -> l.salesOrderDetail.ship(l.quantity));
      o.shipped(
          orders.findLines(List.of(o.getId())).stream().allMatch(l -> l.openQty().signum() <= 0));

      CustomerEntity customer = o.customer();
      if (customer.paymentTerm().isPerShipment()) {
        invoiceBuilder.issue(
            "INVOICE",
            customer.getId(),
            null,
            null,
            null,
            posting,
            lines.stream().map(l -> l.id).toList(),
            List.of(),
            null);
        invoiceBuilder.closeFullyInvoicedOrders(customer.getId());
      }
      Shipment shipped = load(number);
      outbox.publish("Shipment", number, "ShipmentShipped", in.shipDate(), shipped);
      return shipped;
    });
  }

  public Shipment deliver(String number, int expectedVersion, OffsetDateTime deliveredAt) {
    return tx.run(() -> {
      ShipmentHeaderEntity s = lock(number, expectedVersion);
      if (!s.status.equals("SHIPPED")) throw ApiException.invalidState("Shipment is " + s.status);
      OffsetDateTime at =
          deliveredAt != null ? deliveredAt : OffsetDateTime.now(BusinessCalendar.ZONE);
      if (at.isBefore(s.shippedAt))
        throw ApiException.unprocessable("dates", "deliveredAt is before shippedAt");
      s.status = "DELIVERED";
      s.deliveredAt = at;
      Shipment delivered = load(number);
      outbox.publish(
          "Shipment",
          number,
          "ShipmentDelivered",
          at.atZoneSameInstant(BusinessCalendar.ZONE).toLocalDate(),
          delivered);
      return delivered;
    });
  }

  public Shipment cancel(String number, int expectedVersion) {
    return tx.run(() -> {
      ShipmentHeaderEntity s = lock(number, expectedVersion);
      if (!s.isOpen()) throw ApiException.invalidState("Shipment is " + s.status);
      s.status = "CANCELLED";
      Shipment cancelled = load(number);
      outbox.publish("Shipment", number, "ShipmentCancelled", null, cancelled);
      return cancelled;
    });
  }
}
