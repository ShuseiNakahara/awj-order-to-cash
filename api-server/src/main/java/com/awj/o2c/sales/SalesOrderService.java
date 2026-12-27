package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class SalesOrderService {

  public record LineInput(
      @NotBlank String productNumber,
      @NotBlank String quantity,
      String locationCode,
      String unitPrice,
      String unitPriceDiscount,
      LocalDate dueDate) {}

  public record SalesOrderInput(
      @NotBlank String accountNumber,
      String billToAddressCode,
      String shipToAddressCode,
      @NotBlank @Pattern(regexp = "EDI|WEB|SALES_REP|EMAIL_FAX") String orderChannel,
      String purchaseOrderNumber,
      @NotNull LocalDate orderDate,
      LocalDate dueDate,
      String comment,
      @NotEmpty List<@Valid LineInput> lines) {}

  public record Line(
      int lineNumber,
      String productNumber,
      String locationCode,
      String orderQty,
      String shippedQty,
      String cancelledQty,
      String unitListPrice,
      String unitPrice,
      String specialOfferCode,
      String unitPriceDiscount,
      String lineTotal,
      String taxCategoryCode,
      String taxRate,
      String lineStatus) {}

  public record SalesOrder(
      String salesOrderNumber,
      String accountNumber,
      String billToAddressCode,
      String shipToAddressCode,
      String territoryCode,
      String salesPersonNumber,
      String priceListCode,
      String paymentTermCode,
      String currencyCode,
      String exchangeRateToJpy,
      String orderChannel,
      String purchaseOrderNumber,
      LocalDate orderDate,
      LocalDate dueDate,
      String status,
      String cancelReasonCode,
      String subTotal,
      String taxAmt,
      String totalDue,
      List<Line> lines,
      @JsonUnwrapped Audit audit) {}

  record Header(
      long id,
      long customerId,
      long territoryId,
      String accountNumber,
      String status,
      int rowVersion,
      String createdBy,
      String currency,
      SalesOrder order) {}

  private static final String SELECT =
      """
      SELECT o.sales_order_id, o.customer_id, o.territory_id, o.sales_order_number, c.account_number,
             ba.address_code AS bill_to, sa.address_code AS ship_to, t.territory_code, e.employee_number, pl.price_list_code,
             o.payment_term_code, o.currency_code, o.exchange_rate_to_jpy, o.order_channel, o.purchase_order_number,
             o.order_date, o.due_date, o.status, o.cancel_reason_code,
             o.sub_total, o.tax_amt, o.total_due,
             o.created_at, o.created_by, o.updated_at, o.updated_by, o.row_version
      FROM sales.sales_order_header o
      JOIN sales.customer c ON c.customer_id = o.customer_id
      JOIN person.address ba ON ba.address_id = o.bill_to_address_id
      JOIN person.address sa ON sa.address_id = o.ship_to_address_id
      JOIN sales.sales_territory t ON t.territory_id = o.territory_id
      JOIN sales.price_list pl ON pl.price_list_id = o.price_list_id
      LEFT JOIN human_resources.employee e ON e.business_entity_id = o.sales_person_id
      """;

  private final JdbcClient jdbc;
  private final Tx tx;
  private final Refs refs;
  private final DataScope scope;
  private final Outbox outbox;

  public SalesOrderService(JdbcClient jdbc, Tx tx, Refs refs, DataScope scope, Outbox outbox) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.refs = refs;
    this.scope = scope;
    this.outbox = outbox;
  }

  // ------------------------------------------------------------------ read

  private static Header header(ResultSet rs) throws SQLException {
    SalesOrder o =
        new SalesOrder(
            rs.getString("sales_order_number"),
            rs.getString("account_number"),
            rs.getString("bill_to"),
            rs.getString("ship_to"),
            rs.getString("territory_code"),
            rs.getString("employee_number"),
            rs.getString("price_list_code"),
            rs.getString("payment_term_code"),
            rs.getString("currency_code"),
            Money.str(rs.getBigDecimal("exchange_rate_to_jpy")),
            rs.getString("order_channel"),
            rs.getString("purchase_order_number"),
            rs.getObject("order_date", LocalDate.class),
            rs.getObject("due_date", LocalDate.class),
            rs.getString("status"),
            rs.getString("cancel_reason_code"),
            Money.str(rs.getBigDecimal("sub_total")),
            Money.str(rs.getBigDecimal("tax_amt")),
            Money.str(rs.getBigDecimal("total_due")),
            new ArrayList<>(),
            Audit.from(rs));
    return new Header(
        rs.getLong("sales_order_id"),
        rs.getLong("customer_id"),
        rs.getLong("territory_id"),
        rs.getString("account_number"),
        rs.getString("status"),
        rs.getInt("row_version"),
        rs.getString("created_by"),
        rs.getString("currency_code"),
        o);
  }

  private List<SalesOrder> withLines(List<Header> headers) {
    if (headers.isEmpty()) return List.of();
    Map<Long, SalesOrder> byId = new LinkedHashMap<>();
    headers.forEach(h -> byId.put(h.id(), h.order()));
    jdbc.sql(
            """
            SELECT l.sales_order_id, l.line_number, p.product_number, w.location_code, l.order_qty, l.shipped_qty,
                   l.cancelled_qty, l.unit_list_price, l.unit_price, so.special_offer_code, l.unit_price_discount, l.line_total,
                   l.tax_category_code, l.tax_rate, l.line_status
            FROM sales.sales_order_detail l
            JOIN production.product p ON p.product_id = l.product_id
            JOIN production.location w ON w.location_id = l.location_id
            JOIN sales.special_offer so ON so.special_offer_id = l.special_offer_id
            WHERE l.sales_order_id = ANY(:ids) ORDER BY l.sales_order_id, l.line_number
            """)
        .param("ids", headers.stream().map(Header::id).toArray(Long[]::new))
        .query(rs -> {
          byId.get(rs.getLong(1))
              .lines()
              .add(
                  new Line(
                      rs.getInt(2),
                      rs.getString(3),
                      rs.getString(4),
                      Money.str(rs.getBigDecimal(5)),
                      Money.str(rs.getBigDecimal(6)),
                      Money.str(rs.getBigDecimal(7)),
                      Money.str(rs.getBigDecimal(8)),
                      Money.str(rs.getBigDecimal(9)),
                      rs.getString(10),
                      Money.str(rs.getBigDecimal(11)),
                      Money.str(rs.getBigDecimal(12)),
                      rs.getString(13),
                      Money.str(rs.getBigDecimal(14)),
                      rs.getString(15)));
        });
    return List.copyOf(byId.values());
  }

  Header lockHeader(String salesOrderNumber) {
    Header h =
        jdbc.sql(SELECT + " WHERE o.sales_order_number = :n FOR UPDATE OF o")
            .param("n", salesOrderNumber)
            .query((rs, i) -> header(rs))
            .optional()
            .orElseThrow(() -> ApiException.notFound("Sales order", salesOrderNumber));
    scope.assertVisible(h.territoryId(), "Sales order", salesOrderNumber);
    return h;
  }

  public SalesOrder load(String salesOrderNumber) {
    Header h =
        jdbc.sql(SELECT + " WHERE o.sales_order_number = :n")
            .param("n", salesOrderNumber)
            .query((rs, i) -> header(rs))
            .optional()
            .orElseThrow(() -> ApiException.notFound("Sales order", salesOrderNumber));
    scope.assertVisible(h.territoryId(), "Sales order", salesOrderNumber);
    return withLines(List.of(h)).getFirst();
  }

  public SalesOrder get(String salesOrderNumber) {
    return tx.read(() -> load(salesOrderNumber));
  }

  public Page<SalesOrder> list(
      OffsetDateTime since,
      String cursor,
      Integer limitParam,
      String accountNumber,
      String status,
      LocalDate from,
      LocalDate to) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<Header> rows =
          jdbc.sql(
                  SELECT
                      + "WHERE"
                      + Cursor.where("o", "sales_order_number")
                      + """
                      AND (CAST(:cust AS text) IS NULL OR c.account_number = CAST(:cust AS text))
                      AND (CAST(:status AS text) IS NULL OR o.status = CAST(:status AS text))
                      AND (CAST(:from AS date) IS NULL OR o.order_date >= CAST(:from AS date))
                      AND (CAST(:to AS date) IS NULL OR o.order_date <= CAST(:to AS date))
                      AND\
                      """
                      + DataScope.predicate("o.territory_id", visible)
                      + """
                      ORDER BY o.updated_at, o.sales_order_number LIMIT :lim
                      """)
              .params(Cursor.params(since, c))
              .param("cust", accountNumber)
              .param("status", status)
              .param("from", from)
              .param("to", to)
              .param("scopeTerritories", DataScope.array(visible))
              .param("lim", limit + 1)
              .query((rs, i) -> header(rs))
              .list();
      return Page.of(
          withLines(rows), limit, o -> o.audit().updatedAt(), SalesOrder::salesOrderNumber);
    });
  }

  // ---------------------------------------------------------------- create

  private record CustomerCtx(
      long id,
      long territoryId,
      long storeId,
      Long salesPersonId,
      long priceListId,
      String priceListCurrency,
      String paymentTerm,
      String currency,
      String taxTreatment,
      String creditStatus,
      boolean active) {}

  private record ProductCtx(
      long id, String uom, String taxCategory, LocalDate sellStart, LocalDate sellEnd) {}

  /** The customer, if it may place orders. */
  private CustomerCtx orderingCustomer(String accountNumber) {
    CustomerCtx cust =
        jdbc.sql(
                """
                SELECT c.customer_id, c.territory_id, c.store_id, s.sales_person_id, c.price_list_id, pl.currency_code,
                       c.payment_term_code, c.currency_code, c.tax_treatment, c.credit_status, c.is_active
                FROM sales.customer c
                JOIN sales.store s ON s.business_entity_id = c.store_id
                JOIN sales.price_list pl ON pl.price_list_id = c.price_list_id
                WHERE c.account_number = :code
                """)
            .param("code", accountNumber)
            .query((rs, i) ->
                new CustomerCtx(
                    rs.getLong(1),
                    rs.getLong(2),
                    rs.getLong(3),
                    (Long) rs.getObject(4),
                    rs.getLong(5),
                    rs.getString(6),
                    rs.getString(7),
                    rs.getString(8),
                    rs.getString(9),
                    rs.getString(10),
                    rs.getBoolean(11)))
            .optional()
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "unknown-reference", "Unknown accountNumber '" + accountNumber + "'"));
    scope.assertVisible(cust.territoryId(), "Customer", accountNumber);
    if (!cust.active())
      throw ApiException.unprocessable("customer-inactive", "Customer is inactive");
    if (cust.creditStatus().equals("BLOCKED")) {
      throw ApiException.unprocessable("customer-blocked", "Customer is blocked for new orders");
    }
    if (!cust.priceListCurrency().equals(cust.currency())) {
      throw ApiException.unprocessable(
          "configuration", "Customer currency does not match its price list");
    }
    return cust;
  }

  public SalesOrder create(SalesOrderInput in) {
    CustomerCtx cust = orderingCustomer(in.accountNumber());
    long billTo = address(cust.storeId(), in.billToAddressCode(), "Billing");
    long shipTo = address(cust.storeId(), in.shipToAddressCode(), "Shipping");
    Refs.CurrencyRate rate = refs.currencyRate(cust.currency(), in.orderDate());
    long defaultLocation = defaultLocation(shipTo);

    String salesOrderNumber =
        Refs.nextNumber(jdbc, "SO", in.orderDate(), "sales.sales_order_number_seq");
    long orderId =
        jdbc.sql(
                """
                INSERT INTO sales.sales_order_header (sales_order_number, customer_id, bill_to_address_id, ship_to_address_id,
                    territory_id, sales_person_id, price_list_id, payment_term_code, currency_code, currency_rate_id, exchange_rate_to_jpy,
                    order_channel, purchase_order_number, order_date, due_date, comment)
                VALUES (:n, :c, :bill, :ship, :terr, :rep, :pl, :term, :cur, :rateId, :rate, :ch, :po, :od, :due, :comment)
                RETURNING sales_order_id
                """)
            .param("n", salesOrderNumber)
            .param("c", cust.id())
            .param("bill", billTo)
            .param("ship", shipTo)
            .param("terr", cust.territoryId())
            .param("rep", cust.salesPersonId())
            .param("pl", cust.priceListId())
            .param("term", cust.paymentTerm())
            .param("cur", cust.currency())
            .param("rateId", rate.id())
            .param("rate", rate.toJpy())
            .param("ch", in.orderChannel())
            .param("po", in.purchaseOrderNumber())
            .param("od", in.orderDate())
            .param("due", in.dueDate())
            .param("comment", in.comment())
            .query(Long.class)
            .single();

    int minor = BusinessCalendar.minorUnit(cust.currency());
    int lineNo = 0;
    for (LineInput li : in.lines()) {
      lineNo++;
      addLine(orderId, lineNo, in, li, cust, defaultLocation);
    }
    jdbc.sql(
            """
            WITH per_rate AS (
                SELECT sum(line_total) AS taxable, tax_rate FROM sales.sales_order_detail
                WHERE sales_order_id = :o GROUP BY tax_rate
            ), t AS (
                SELECT sum(taxable) AS sub, sum(trunc(taxable * tax_rate, :minor)) AS tax FROM per_rate
            )
            UPDATE sales.sales_order_header SET sub_total = t.sub, tax_amt = t.tax, total_due = t.sub + t.tax
            FROM t WHERE sales_order_id = :o
            """)
        .param("o", orderId)
        .param("minor", minor)
        .update();
    SalesOrder created = load(salesOrderNumber);
    outbox.publish("SalesOrder", salesOrderNumber, "SalesOrderCreated", in.orderDate(), created);
    return created;
  }

  private void addLine(
      long orderId,
      int lineNo,
      SalesOrderInput in,
      LineInput li,
      CustomerCtx cust,
      long defaultLocation) {
    ProductCtx prod = sellableProduct(li.productNumber(), in.orderDate());
    BigDecimal qty = Money.required("quantity", li.quantity());
    if (qty.signum() <= 0) throw ApiException.badRequest("quantity must be positive");
    BigDecimal listPrice =
        jdbc.sql(
                """
                SELECT unit_price FROM sales.price_list_item
                WHERE price_list_id = :pl AND product_id = :p AND start_date <= :d AND (end_date IS NULL OR end_date >= :d)
                """)
            .param("pl", cust.priceListId())
            .param("p", prod.id())
            .param("d", in.orderDate())
            .query(BigDecimal.class)
            .optional()
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "no-price", "No price for " + li.productNumber() + " on " + in.orderDate()));
    BigDecimal unitPrice = listPrice;
    boolean negotiated = li.unitPrice() != null || li.unitPriceDiscount() != null;
    Offer offer = bestOffer(prod.id(), in.orderDate(), qty, negotiated);
    BigDecimal discount = offer.discountPct();
    if (negotiated) {
      if (!mayOverridePrice()) {
        throw ApiException.forbidden(
            "Price override requires sales.manager and scope orders.price_override");
      }
      if (li.unitPrice() != null) unitPrice = Money.required("unitPrice", li.unitPrice());
      if (li.unitPriceDiscount() != null)
        discount = Money.required("unitPriceDiscount", li.unitPriceDiscount());
    }
    String taxCategory = cust.taxTreatment().equals("EXPORT") ? "EXPORT" : prod.taxCategory();
    BigDecimal taxRate =
        jdbc.sql(
                """
                SELECT tax_rate FROM sales.sales_tax_rate
                WHERE tax_category_code = :t AND start_date <= :d AND (end_date IS NULL OR end_date >= :d)
                """)
            .param("t", taxCategory)
            .param("d", in.orderDate())
            .query(BigDecimal.class)
            .single();
    BigDecimal amount =
        Money.round(
            qty.multiply(unitPrice).multiply(BigDecimal.ONE.subtract(discount)),
            BusinessCalendar.minorUnit(cust.currency()));
    jdbc.sql(
            """
            INSERT INTO sales.sales_order_detail (sales_order_id, line_number, product_id, special_offer_id, location_id, unit_measure_code,
                order_qty, unit_list_price, unit_price, unit_price_discount, line_total, tax_category_code, tax_rate,
                due_date)
            VALUES (:o, :n, :p, :offer, :w, :uom, :q, :lp, :up, :disc, :amt, :tc, :tr, :due)
            """)
        .param("o", orderId)
        .param("n", lineNo)
        .param("p", prod.id())
        .param("offer", offer.id())
        .param("w", li.locationCode() == null ? defaultLocation : refs.location(li.locationCode()))
        .param("uom", prod.uom())
        .param("q", qty)
        .param("lp", listPrice)
        .param("up", unitPrice)
        .param("disc", discount)
        .param("amt", amount)
        .param("tc", taxCategory)
        .param("tr", taxRate)
        .param("due", li.dueDate() == null ? in.dueDate() : li.dueDate())
        .update();
  }

  private ProductCtx sellableProduct(String productNumber, LocalDate orderDate) {
    ProductCtx prod =
        jdbc.sql(
                """
                SELECT product_id, unit_measure_code, tax_category_code, sell_start_date, sell_end_date FROM production.product WHERE product_number = :productNumber
                """)
            .param("productNumber", productNumber)
            .query((rs, i) ->
                new ProductCtx(
                    rs.getLong(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getObject(4, LocalDate.class),
                    rs.getObject(5, LocalDate.class)))
            .optional()
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "unknown-reference", "Unknown productNumber '" + productNumber + "'"));
    if (orderDate.isBefore(prod.sellStart())
        || (prod.sellEnd() != null && orderDate.isAfter(prod.sellEnd()))) {
      throw ApiException.unprocessable(
          "not-sellable", productNumber + " is not sellable on " + orderDate);
    }
    return prod;
  }

  private static boolean mayOverridePrice() {
    return CurrentPrincipal.get().hasAnyRole(Roles.SALES_MANAGER, Roles.ADMIN)
        && SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
            .anyMatch(a -> a.getAuthority().equals("SCOPE_orders.price_override"));
  }

  private record Offer(long id, BigDecimal discountPct) {}

  /**
   * The largest discount among the special offers that cover the product, date and quantity (both
   * ends inclusive). Every product belongs to NO_DISCOUNT, so there is always one; a negotiated
   * price does not add up with an offer.
   */
  private Offer bestOffer(long productId, LocalDate orderDate, BigDecimal qty, boolean negotiated) {
    return jdbc.sql(
            """
            SELECT o.special_offer_id, o.discount_pct
            FROM sales.special_offer o JOIN sales.special_offer_product sp ON sp.special_offer_id = o.special_offer_id
            WHERE sp.product_id = :p AND :d BETWEEN o.start_date AND o.end_date
              AND :q >= o.min_qty AND (o.max_qty IS NULL OR :q <= o.max_qty)
              AND (o.special_offer_code = 'NO_DISCOUNT' OR NOT :negotiated)
            ORDER BY o.discount_pct DESC, o.special_offer_id LIMIT 1
            """)
        .param("p", productId)
        .param("d", orderDate)
        .param("q", qty)
        .param("negotiated", negotiated)
        .query((rs, i) -> new Offer(rs.getLong(1), rs.getBigDecimal(2)))
        .single();
  }

  private long address(long storeId, String addressCode, String type) {
    return jdbc.sql(
            """
            SELECT a.address_id FROM person.business_entity_address ba
            JOIN person.address_type t ON t.address_type_id = ba.address_type_id AND t.name = :type
            JOIN person.address a ON a.address_id = ba.address_id
            WHERE ba.business_entity_id = :s AND (CAST(:code AS text) IS NULL OR a.address_code = CAST(:code AS text))
            ORDER BY a.address_code LIMIT 1
            """)
        .param("s", storeId)
        .param("type", type)
        .param("code", addressCode)
        .query(Long.class)
        .optional()
        .orElseThrow(() ->
            ApiException.unprocessable(
                "unknown-reference",
                "No " + type + " address" + (addressCode == null ? "" : " '" + addressCode + "'")));
  }

  /** West Japan ships from Kansai, everything else (incl. export) from Kanto. */
  private long defaultLocation(long shipToAddressId) {
    return jdbc.sql(
            """
            SELECT l.location_id FROM person.address a
            JOIN person.state_province s ON s.state_province_id = a.state_province_id
            JOIN production.location l ON l.location_code =
                 CASE WHEN s.area_name IN ('近畿', '中国', '四国', '九州・沖縄') THEN 'WH-KANSAI' ELSE 'WH-KANTO' END
            WHERE a.address_id = :a
            """)
        .param("a", shipToAddressId)
        .query(Long.class)
        .single();
  }

  // --------------------------------------------------------------- actions

  /**
   * Exposure in JPY = open receivables + shipped-not-invoiced + open order backlog (all tax
   * included).
   */
  BigDecimal exposureJpy(long customerId) {
    return jdbc.sql(
            """
            SELECT
              COALESCE((SELECT sum((i.total_due - COALESCE((SELECT sum(a.applied_amount) FROM ar.receipt_application a
                                                               WHERE a.invoice_id = i.invoice_id), 0)) * i.exchange_rate_to_jpy)
                        FROM billing.invoice_header i WHERE i.customer_id = :c AND i.status = 'ISSUED'), 0)
            + COALESCE((SELECT sum(sl.quantity * l.unit_price * (1 - l.unit_price_discount) * (1 + l.tax_rate) * o.exchange_rate_to_jpy)
                        FROM fulfillment.shipment_detail sl
                        JOIN fulfillment.shipment_header s ON s.shipment_id = sl.shipment_id
                        JOIN sales.sales_order_detail l ON l.sales_order_detail_id = sl.sales_order_detail_id
                        JOIN sales.sales_order_header o ON o.sales_order_id = l.sales_order_id
                        WHERE o.customer_id = :c AND s.status IN ('SHIPPED', 'DELIVERED')
                          AND NOT EXISTS (SELECT 1 FROM billing.invoice_detail il JOIN billing.invoice_header i ON i.invoice_id = il.invoice_id
                                          WHERE il.shipment_detail_id = sl.shipment_detail_id AND i.status <> 'VOID')), 0)
            + COALESCE((SELECT sum((l.order_qty - l.shipped_qty - l.cancelled_qty)
                                   * l.unit_price * (1 - l.unit_price_discount) * (1 + l.tax_rate) * o.exchange_rate_to_jpy)
                        FROM sales.sales_order_detail l JOIN sales.sales_order_header o ON o.sales_order_id = l.sales_order_id
                        WHERE o.customer_id = :c AND o.status IN ('CONFIRMED', 'PARTIALLY_SHIPPED')
                          AND l.line_status <> 'CANCELLED'), 0)
            """)
        .param("c", customerId)
        .query(BigDecimal.class)
        .single();
  }

  public SalesOrder confirm(String salesOrderNumber, int expectedVersion) {
    return tx.run(() -> {
      Header h = lockHeader(salesOrderNumber);
      ETags.check(expectedVersion, h.rowVersion(), "Sales order");
      if (!h.status().equals("DRAFT"))
        throw ApiException.invalidState("Only DRAFT orders can be confirmed");
      record Credit(BigDecimal limit, String status) {}
      Credit credit =
          jdbc.sql(
                  "SELECT credit_limit_jpy, credit_status FROM sales.customer WHERE customer_id = :c")
              .param("c", h.customerId())
              .query((rs, i) -> new Credit(rs.getBigDecimal(1), rs.getString(2)))
              .single();
      BigDecimal exposure = exposureJpy(h.customerId());
      BigDecimal thisOrder =
          new BigDecimal(h.order().totalDue())
              .multiply(new BigDecimal(h.order().exchangeRateToJpy()))
              .setScale(0, RoundingMode.HALF_UP);
      boolean hold =
          !credit.status().equals("ACTIVE")
              || exposure.add(thisOrder).compareTo(credit.limit()) > 0;
      String next = hold ? "CREDIT_HOLD" : "CONFIRMED";
      jdbc.sql("UPDATE sales.sales_order_header SET status = :s WHERE sales_order_id = :id")
          .param("s", next)
          .param("id", h.id())
          .update();
      if (hold) {
        outbox.publish(
            "SalesOrder",
            salesOrderNumber,
            "SalesOrderCreditHeld",
            null,
            Outbox.payload(
                "salesOrderNumber",
                salesOrderNumber,
                "accountNumber",
                h.accountNumber(),
                "creditLimitJpy",
                Money.str(credit.limit()),
                "creditStatus",
                credit.status(),
                "exposureJpy",
                Money.str(exposure.setScale(0, RoundingMode.HALF_UP)),
                "orderAmountJpy",
                Money.str(thisOrder)));
      } else {
        outbox.publish(
            "SalesOrder",
            salesOrderNumber,
            "SalesOrderConfirmed",
            null,
            Outbox.payload(
                "salesOrderNumber",
                salesOrderNumber,
                "accountNumber",
                h.accountNumber(),
                "orderAmountJpy",
                Money.str(thisOrder)));
      }
      return load(salesOrderNumber);
    });
  }

  public SalesOrder releaseCreditHold(String salesOrderNumber, int expectedVersion) {
    CurrentPrincipal p = CurrentPrincipal.get();
    return tx.run(() -> {
      Header h = lockHeader(salesOrderNumber);
      ETags.check(expectedVersion, h.rowVersion(), "Sales order");
      if (!h.status().equals("CREDIT_HOLD"))
        throw ApiException.invalidState("Order is not on credit hold");
      if (h.createdBy().equals(p.name())) {
        throw ApiException.forbidden(
            "Segregation of duties: the order's creator cannot release its credit hold");
      }
      jdbc.sql(
              "UPDATE sales.sales_order_header SET status = 'CONFIRMED' WHERE sales_order_id = :id")
          .param("id", h.id())
          .update();
      outbox.publish(
          "SalesOrder",
          salesOrderNumber,
          "SalesOrderCreditReleased",
          null,
          Outbox.payload("salesOrderNumber", salesOrderNumber, "accountNumber", h.accountNumber()));
      return load(salesOrderNumber);
    });
  }

  public SalesOrder cancel(String salesOrderNumber, int expectedVersion, String reasonCode) {
    return tx.run(() -> {
      Header h = lockHeader(salesOrderNumber);
      ETags.check(expectedVersion, h.rowVersion(), "Sales order");
      if (!Set.of("DRAFT", "CREDIT_HOLD", "CONFIRMED").contains(h.status())) {
        throw ApiException.invalidState(
            "Only DRAFT, CREDIT_HOLD or CONFIRMED orders can be cancelled");
      }
      jdbc.sql(
              """
              UPDATE fulfillment.shipment_header SET status = 'CANCELLED'
              WHERE sales_order_id = :id AND status IN ('PLANNED', 'PICKED')
              """)
          .param("id", h.id())
          .update();
      jdbc.sql(
              """
              UPDATE sales.sales_order_detail
              SET cancelled_qty = order_qty - shipped_qty, line_status = 'CANCELLED'
              WHERE sales_order_id = :id
              """)
          .param("id", h.id())
          .update();
      jdbc.sql(
              "UPDATE sales.sales_order_header SET status = 'CANCELLED', cancel_reason_code = :r WHERE sales_order_id = :id")
          .param("r", reasonCode)
          .param("id", h.id())
          .update();
      outbox.publish(
          "SalesOrder",
          salesOrderNumber,
          "SalesOrderCancelled",
          null,
          Outbox.payload(
              "salesOrderNumber",
              salesOrderNumber,
              "accountNumber",
              h.accountNumber(),
              "reasonCode",
              reasonCode));
      return load(salesOrderNumber);
    });
  }
}
