package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.InvoiceBuilder;
import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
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

  private record Head(
      long id,
      long orderId,
      long customerId,
      long territoryId,
      String status,
      int rowVersion,
      Shipment shipment) {}

  private static final String SELECT =
      """
      SELECT s.shipment_id, s.sales_order_id, o.customer_id, o.territory_id, s.shipment_number, o.sales_order_number,
             c.account_number, w.location_code, s.status, s.planned_ship_date, s.ship_date, s.posting_date,
             sm.ship_method_code, s.tracking_number, s.picked_at, s.shipped_at, s.delivered_at,
             (SELECT min(i.invoice_number) FROM billing.invoice_detail il
                JOIN billing.invoice_header i ON i.invoice_id = il.invoice_id AND i.status <> 'VOID'
                JOIN fulfillment.shipment_detail x ON x.shipment_detail_id = il.shipment_detail_id
               WHERE x.shipment_id = s.shipment_id) AS invoice_number,
             s.created_at, s.created_by, s.updated_at, s.updated_by, s.row_version
      FROM fulfillment.shipment_header s
      JOIN sales.sales_order_header o ON o.sales_order_id = s.sales_order_id
      JOIN sales.customer c ON c.customer_id = o.customer_id
      JOIN production.location w ON w.location_id = s.location_id
      LEFT JOIN purchasing.ship_method sm ON sm.ship_method_id = s.ship_method_id
      """;

  private final JdbcClient jdbc;
  private final Tx tx;
  private final Refs refs;
  private final DataScope scope;
  private final Outbox outbox;
  private final InvoiceBuilder invoices;

  public ShipmentService(
      JdbcClient jdbc, Tx tx, Refs refs, DataScope scope, Outbox outbox, InvoiceBuilder invoices) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.refs = refs;
    this.scope = scope;
    this.outbox = outbox;
    this.invoices = invoices;
  }

  private static Head head(ResultSet rs) throws SQLException {
    return new Head(
        rs.getLong("shipment_id"),
        rs.getLong("sales_order_id"),
        rs.getLong("customer_id"),
        rs.getLong("territory_id"),
        rs.getString("status"),
        rs.getInt("row_version"),
        new Shipment(
            rs.getString("shipment_number"),
            rs.getString("sales_order_number"),
            rs.getString("account_number"),
            rs.getString("location_code"),
            rs.getString("status"),
            rs.getObject("planned_ship_date", LocalDate.class),
            rs.getObject("ship_date", LocalDate.class),
            rs.getObject("posting_date", LocalDate.class),
            rs.getString("ship_method_code"),
            rs.getString("tracking_number"),
            rs.getObject("picked_at", OffsetDateTime.class),
            rs.getObject("shipped_at", OffsetDateTime.class),
            rs.getObject("delivered_at", OffsetDateTime.class),
            rs.getString("invoice_number"),
            new ArrayList<>(),
            Audit.from(rs)));
  }

  private List<Shipment> withLines(List<Head> heads) {
    if (heads.isEmpty()) return List.of();
    Map<Long, Shipment> byId = new LinkedHashMap<>();
    heads.forEach(h -> byId.put(h.id(), h.shipment()));
    jdbc.sql(
            """
            SELECT sl.shipment_id, sl.line_number, ol.line_number, p.product_number, sl.quantity
            FROM fulfillment.shipment_detail sl
            JOIN sales.sales_order_detail ol ON ol.sales_order_detail_id = sl.sales_order_detail_id
            JOIN production.product p ON p.product_id = sl.product_id
            WHERE sl.shipment_id = ANY(:ids) ORDER BY 1, 2
            """)
        .param("ids", heads.stream().map(Head::id).toArray(Long[]::new))
        .query(rs -> {
          byId.get(rs.getLong(1))
              .lines()
              .add(
                  new ShipmentLine(
                      rs.getInt(2), rs.getInt(3), rs.getString(4), Money.str(rs.getBigDecimal(5))));
        });
    return List.copyOf(byId.values());
  }

  private Head head(String number, boolean lock) {
    Head h =
        jdbc.sql(SELECT + " WHERE s.shipment_number = :n" + (lock ? " FOR UPDATE OF s" : ""))
            .param("n", number)
            .query((rs, i) -> head(rs))
            .optional()
            .orElseThrow(() -> ApiException.notFound("Shipment", number));
    scope.assertVisible(h.territoryId(), "Shipment", number);
    return h;
  }

  public Shipment load(String number) {
    return withLines(List.of(head(number, false))).getFirst();
  }

  public Shipment get(String number) {
    return tx.read(() -> load(number));
  }

  public Page<Shipment> list(OffsetDateTime since, String cursor, Integer limitParam) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<Head> rows =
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
              .query((rs, i) -> head(rs))
              .list();
      return Page.of(withLines(rows), limit, s -> s.audit().updatedAt(), Shipment::shipmentNumber);
    });
  }

  // ------------------------------------------------------------------ 作成

  public Shipment create(ShipmentInput in) {
    record Order(long id, long territoryId, String status, LocalDate orderDate) {}
    Order order =
        jdbc.sql(
                """
                SELECT sales_order_id, territory_id, status, order_date FROM sales.sales_order_header
                WHERE sales_order_number = :n FOR UPDATE
                """)
            .param("n", in.salesOrderNumber())
            .query((rs, i) ->
                new Order(
                    rs.getLong(1),
                    rs.getLong(2),
                    rs.getString(3),
                    rs.getObject(4, LocalDate.class)))
            .optional()
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "unknown-reference",
                    "Unknown salesOrderNumber '" + in.salesOrderNumber() + "'"));
    scope.assertVisible(order.territoryId(), "Sales order", in.salesOrderNumber());
    if (!Set.of("CONFIRMED", "PARTIALLY_SHIPPED").contains(order.status())) {
      throw ApiException.invalidState(
          "Order " + in.salesOrderNumber() + " is " + order.status() + " and cannot be shipped");
    }
    long location = refs.location(in.locationCode()).getId();
    long shipTo =
        jdbc.sql(
                "SELECT ship_to_address_id FROM sales.sales_order_header WHERE sales_order_id = :o")
            .param("o", order.id())
            .query(Long.class)
            .single();
    String number =
        Refs.nextNumber(jdbc, "SH", in.plannedShipDate(), "fulfillment.shipment_number_seq");
    long shipmentId =
        jdbc.sql(
                """
                INSERT INTO fulfillment.shipment_header (shipment_number, sales_order_id, location_id, ship_to_address_id, planned_ship_date)
                VALUES (:n, :o, :w, :st, :d) RETURNING shipment_id
                """)
            .param("n", number)
            .param("o", order.id())
            .param("w", location)
            .param("st", shipTo)
            .param("d", in.plannedShipDate())
            .query(Long.class)
            .single();
    int lineNo = 0;
    Set<Integer> seen = new HashSet<>();
    for (ShipmentLineInput li : in.lines()) {
      if (!seen.add(li.orderLineNumber()))
        throw ApiException.badRequest("duplicate orderLineNumber " + li.orderLineNumber());
      BigDecimal qty = Money.required("quantity", li.quantity());
      if (qty.signum() <= 0) throw ApiException.badRequest("quantity must be positive");
      record OL(long id, long productId, BigDecimal remaining, String status) {}
      OL ol =
          jdbc.sql(
                  """
                  SELECT l.sales_order_detail_id, l.product_id,
                         l.order_qty - l.shipped_qty - l.cancelled_qty
                           - COALESCE((SELECT sum(sl.quantity) FROM fulfillment.shipment_detail sl
                                       JOIN fulfillment.shipment_header s ON s.shipment_id = sl.shipment_id
                                       WHERE sl.sales_order_detail_id = l.sales_order_detail_id
                                         AND s.status IN ('PLANNED', 'PICKED')), 0),
                         l.line_status
                  FROM sales.sales_order_detail l WHERE l.sales_order_id = :o AND l.line_number = :n
                  """)
              .param("o", order.id())
              .param("n", li.orderLineNumber())
              .query((rs, i) ->
                  new OL(rs.getLong(1), rs.getLong(2), rs.getBigDecimal(3), rs.getString(4)))
              .optional()
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference", "Unknown orderLineNumber " + li.orderLineNumber()));
      if (qty.compareTo(ol.remaining()) > 0) {
        throw ApiException.unprocessable(
            "over-shipment",
            "Line "
                + li.orderLineNumber()
                + ": quantity "
                + qty.toPlainString()
                + " exceeds open quantity "
                + ol.remaining().stripTrailingZeros().toPlainString());
      }
      jdbc.sql(
              """
              INSERT INTO fulfillment.shipment_detail (shipment_id, line_number, sales_order_detail_id, product_id, quantity, standard_cost)
              VALUES (:s, :n, :ol, :p, :q, :cost)
              """)
          .param("s", shipmentId)
          .param("n", ++lineNo)
          .param("ol", ol.id())
          .param("p", ol.productId())
          .param("q", qty)
          .param("cost", standardCost(ol.productId(), in.plannedShipDate()))
          .update();
    }
    Shipment s = load(number);
    outbox.publish("Shipment", number, "ShipmentPlanned", in.plannedShipDate(), s);
    return s;
  }

  private BigDecimal standardCost(long productId, LocalDate asOf) {
    return jdbc.sql(
            """
            SELECT COALESCE(
                (SELECT standard_cost FROM production.product_cost_history
                 WHERE product_id = :p AND start_date <= :d AND (end_date IS NULL OR end_date >= :d)),
                (SELECT standard_cost FROM production.product WHERE product_id = :p))
            """)
        .param("p", productId)
        .param("d", asOf)
        .query(BigDecimal.class)
        .single();
  }

  // ------------------------------------------------------------------ 操作

  public Shipment ship(String number, int expectedVersion, ShipInput in) {
    return tx.run(() -> {
      Head h = head(number, true);
      ETags.check(expectedVersion, h.rowVersion(), "Shipment");
      if (!Set.of("PLANNED", "PICKED").contains(h.status())) {
        throw ApiException.invalidState("Shipment is " + h.status());
      }
      record Order(String status, LocalDate orderDate) {}
      Order o =
          jdbc.sql(
                  "SELECT status, order_date FROM sales.sales_order_header WHERE sales_order_id = :o FOR UPDATE")
              .param("o", h.orderId())
              .query((rs, i) -> new Order(rs.getString(1), rs.getObject(2, LocalDate.class)))
              .single();
      if (!Set.of("CONFIRMED", "PARTIALLY_SHIPPED").contains(o.status())) {
        throw ApiException.invalidState("Order is " + o.status() + "; goods issue is blocked");
      }
      if (in.shipDate().isBefore(o.orderDate()))
        throw ApiException.unprocessable("dates", "shipDate is before orderDate");
      LocalDate posting =
          jdbc.sql(
                  """
                  SELECT CASE WHEN f.status = 'OPEN' THEN CAST(:d AS date)
                              ELSE (SELECT min(n.start_date) FROM finance.fiscal_period n
                                    WHERE n.status = 'OPEN' AND n.start_date > :d) END
                  FROM finance.fiscal_period f WHERE CAST(:d AS date) BETWEEN f.start_date AND f.end_date
                  """)
              .param("d", in.shipDate())
              .query(LocalDate.class)
              .optional()
              .orElse(null);
      if (posting == null)
        throw ApiException.unprocessable(
            "no-open-period", "No open fiscal period for " + in.shipDate());
      OffsetDateTime shippedAt =
          in.shippedAt() != null ? in.shippedAt() : OffsetDateTime.now(BusinessCalendar.ZONE);
      OffsetDateTime pickedAt = in.pickedAt() != null ? in.pickedAt() : shippedAt;
      if (pickedAt.isAfter(shippedAt))
        throw ApiException.unprocessable("dates", "pickedAt is after shippedAt");
      jdbc.sql(
              """
              UPDATE fulfillment.shipment_detail sl SET standard_cost = COALESCE(
                  (SELECT h.standard_cost FROM production.product_cost_history h
                   WHERE h.product_id = sl.product_id AND h.start_date <= :d AND (h.end_date IS NULL OR h.end_date >= :d)),
                  sl.standard_cost)
              WHERE sl.shipment_id = :s
              """)
          .param("d", in.shipDate())
          .param("s", h.id())
          .update();
      jdbc.sql(
              """
              UPDATE fulfillment.shipment_header SET status = 'SHIPPED', ship_date = :d, posting_date = :pd,
                  picked_at = COALESCE(picked_at, :picked), shipped_at = :shipped,
                  ship_method_id = COALESCE(:method, ship_method_id), tracking_number = :track
              WHERE shipment_id = :s
              """)
          .param("d", in.shipDate())
          .param("pd", posting)
          .param("picked", pickedAt)
          .param("shipped", shippedAt)
          .param(
              "method",
              refs.shipMethod(in.shipMethodCode() == null ? "CARRIER_A" : in.shipMethodCode())
                  .getId())
          .param("track", in.trackingNumber())
          .param("s", h.id())
          .update();
      jdbc.sql(
              """
              UPDATE sales.sales_order_detail l
              SET shipped_qty = l.shipped_qty + sl.quantity,
                  line_status = CASE WHEN l.shipped_qty + sl.quantity + l.cancelled_qty >= l.order_qty
                                     THEN 'SHIPPED' ELSE 'PARTIALLY_SHIPPED' END
              FROM fulfillment.shipment_detail sl
              WHERE sl.shipment_id = :s AND sl.sales_order_detail_id = l.sales_order_detail_id
              """)
          .param("s", h.id())
          .update();
      jdbc.sql(
              """
              UPDATE sales.sales_order_header o SET status = x.next
              FROM (SELECT CASE WHEN bool_and(shipped_qty + cancelled_qty >= order_qty)
                                THEN 'SHIPPED' ELSE 'PARTIALLY_SHIPPED' END AS next
                    FROM sales.sales_order_detail WHERE sales_order_id = :o) x
              WHERE o.sales_order_id = :o AND o.status <> x.next
              """)
          .param("o", h.orderId())
          .update();

      String method =
          jdbc.sql(
                  """
                  SELECT t.billing_method FROM sales.customer c JOIN finance.payment_term t USING (payment_term_code)
                  WHERE c.customer_id = :c
                  """)
              .param("c", h.customerId())
              .query(String.class)
              .single();
      if (method.equals("PER_SHIPMENT")) {
        List<Long> lines =
            jdbc.sql(
                    "SELECT shipment_detail_id FROM fulfillment.shipment_detail WHERE shipment_id = :s")
                .param("s", h.id())
                .query(Long.class)
                .list();
        invoices.issue(
            "INVOICE", h.customerId(), null, null, null, posting, lines, List.of(), null);
        invoices.closeFullyInvoicedOrders(h.customerId());
      }
      Shipment s = load(number);
      outbox.publish("Shipment", number, "ShipmentShipped", in.shipDate(), s);
      return s;
    });
  }

  public Shipment deliver(String number, int expectedVersion, OffsetDateTime deliveredAt) {
    return tx.run(() -> {
      Head h = head(number, true);
      ETags.check(expectedVersion, h.rowVersion(), "Shipment");
      if (!h.status().equals("SHIPPED"))
        throw ApiException.invalidState("Shipment is " + h.status());
      OffsetDateTime at =
          deliveredAt != null ? deliveredAt : OffsetDateTime.now(BusinessCalendar.ZONE);
      if (at.isBefore(h.shipment().shippedAt()))
        throw ApiException.unprocessable("dates", "deliveredAt is before shippedAt");
      jdbc.sql(
              "UPDATE fulfillment.shipment_header SET status = 'DELIVERED', delivered_at = :at WHERE shipment_id = :s")
          .param("at", at)
          .param("s", h.id())
          .update();
      Shipment s = load(number);
      outbox.publish(
          "Shipment",
          number,
          "ShipmentDelivered",
          at.atZoneSameInstant(BusinessCalendar.ZONE).toLocalDate(),
          s);
      return s;
    });
  }

  public Shipment cancel(String number, int expectedVersion) {
    return tx.run(() -> {
      Head h = head(number, true);
      ETags.check(expectedVersion, h.rowVersion(), "Shipment");
      if (!Set.of("PLANNED", "PICKED").contains(h.status()))
        throw ApiException.invalidState("Shipment is " + h.status());
      jdbc.sql("UPDATE fulfillment.shipment_header SET status = 'CANCELLED' WHERE shipment_id = :s")
          .param("s", h.id())
          .update();
      Shipment s = load(number);
      outbox.publish("Shipment", number, "ShipmentCancelled", null, s);
      return s;
    });
  }
}
