package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import com.awj.o2c.person.AddressEntity;
import com.awj.o2c.person.ContactPointRepository;
import com.awj.o2c.production.LocationEntity;
import com.awj.o2c.production.ProductEntity;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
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

  private static final String SELECT =
      """
      SELECT o.sales_order_number
      FROM sales.sales_order_header o
      JOIN sales.customer c ON c.customer_id = o.customer_id
      """;

  private final JdbcClient jdbc;
  private final EntityManager em;
  private final SalesOrderRepository orders;
  private final PriceListItemRepository prices;
  private final SpecialOfferRepository specialOffers;
  private final ContactPointRepository contactPoints;
  private final Tx tx;
  private final Refs refs;
  private final DataScope scope;
  private final Outbox outbox;

  public SalesOrderService(
      JdbcClient jdbc,
      EntityManager em,
      SalesOrderRepository orders,
      PriceListItemRepository prices,
      SpecialOfferRepository specialOffers,
      ContactPointRepository contactPoints,
      Tx tx,
      Refs refs,
      DataScope scope,
      Outbox outbox) {
    this.jdbc = jdbc;
    this.em = em;
    this.orders = orders;
    this.prices = prices;
    this.specialOffers = specialOffers;
    this.contactPoints = contactPoints;
    this.tx = tx;
    this.refs = refs;
    this.scope = scope;
    this.outbox = outbox;
  }

  // ------------------------------------------------------------------ 参照

  private static SalesOrder order(SalesOrderHeaderEntity o, List<Line> lines) {
    return new SalesOrder(
        o.salesOrderNumber,
        o.customer.accountNumber(),
        o.billToAddress.addressCode(),
        o.shipToAddress.addressCode(),
        o.territory.territoryCode(),
        o.salesPerson == null ? null : o.salesPerson.employee().employeeNumber(),
        o.priceList.priceListCode(),
        o.paymentTerm.paymentTermCode(),
        o.currencyCode,
        Money.str(o.exchangeRateToJpy),
        o.orderChannel,
        o.purchaseOrderNumber,
        o.orderDate,
        o.dueDate,
        o.status,
        o.cancelReasonCode,
        Money.str(o.subTotal),
        Money.str(o.taxAmt),
        Money.str(o.totalDue),
        lines,
        o.audit());
  }

  private static Line line(SalesOrderDetailEntity l) {
    return new Line(
        l.lineNumber,
        l.product.productNumber(),
        l.location.locationCode(),
        Money.str(l.orderQty),
        Money.str(l.shippedQty),
        Money.str(l.cancelledQty),
        Money.str(l.unitListPrice),
        Money.str(l.unitPrice),
        l.specialOffer.specialOfferCode(),
        Money.str(l.unitPriceDiscount),
        Money.str(l.lineTotal),
        l.taxCategoryCode,
        Money.str(l.taxRate),
        l.lineStatus);
  }

  private List<SalesOrder> withLines(List<SalesOrderHeaderEntity> headers) {
    if (headers.isEmpty()) return List.of();
    Map<Long, List<Line>> lines =
        orders.findLines(headers.stream().map(o -> o.id).toList()).stream()
            .collect(
                Collectors.groupingBy(
                    l -> l.salesOrder.getId(),
                    Collectors.mapping(SalesOrderService::line, Collectors.toList())));
    return headers.stream().map(o -> order(o, lines.getOrDefault(o.id, List.of()))).toList();
  }

  private SalesOrderHeaderEntity lock(String salesOrderNumber, int expectedVersion) {
    SalesOrderHeaderEntity o =
        orders
            .findForUpdateBySalesOrderNumber(salesOrderNumber)
            .orElseThrow(() -> ApiException.notFound("Sales order", salesOrderNumber));
    scope.assertVisible(o.territory.getId(), "Sales order", salesOrderNumber);
    ETags.check(expectedVersion, o.audit().rowVersion(), "Sales order");
    return o;
  }

  private SalesOrder load(String salesOrderNumber) {
    tx.sync();
    SalesOrderHeaderEntity o =
        orders
            .findBySalesOrderNumber(salesOrderNumber)
            .orElseThrow(() -> ApiException.notFound("Sales order", salesOrderNumber));
    scope.assertVisible(o.territory.getId(), "Sales order", salesOrderNumber);
    return withLines(List.of(o)).getFirst();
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
      List<String> keys =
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
              .query(String.class)
              .list();
      return Page.of(
          withLines(
              keys.stream().map(k -> orders.findBySalesOrderNumber(k).orElseThrow()).toList()),
          limit,
          o -> o.audit().updatedAt(),
          SalesOrder::salesOrderNumber);
    });
  }

  // ------------------------------------------------------------------ 作成

  /** 注文が可能な場合に、得意先を返す。 */
  private CustomerEntity orderingCustomer(String accountNumber) {
    CustomerEntity cust = refs.customer(accountNumber);
    scope.assertVisible(cust.territory().getId(), "Customer", accountNumber);
    if (!cust.active())
      throw ApiException.unprocessable("customer-inactive", "Customer is inactive");
    if (cust.creditStatus().equals("BLOCKED")) {
      throw ApiException.unprocessable("customer-blocked", "Customer is blocked for new orders");
    }
    if (!cust.priceList().currencyCode().equals(cust.currencyCode())) {
      throw ApiException.unprocessable(
          "configuration", "Customer currency does not match its price list");
    }
    return cust;
  }

  public SalesOrder create(SalesOrderInput in) {
    CustomerEntity cust = orderingCustomer(in.accountNumber());
    SalesOrderHeaderEntity o = new SalesOrderHeaderEntity();
    o.customer = cust;
    o.billToAddress = address(cust.store().getId(), in.billToAddressCode(), "Billing");
    o.shipToAddress = address(cust.store().getId(), in.shipToAddressCode(), "Shipping");
    Refs.CurrencyRate rate = refs.currencyRate(cust.currencyCode(), in.orderDate());
    o.currencyRate = rate.entity();
    o.exchangeRateToJpy = rate.toJpy();
    LocationEntity defaultLocation = defaultLocation(o.shipToAddress);

    o.salesOrderNumber =
        Refs.nextNumber(jdbc, "SO", in.orderDate(), "sales.sales_order_number_seq");
    o.territory = cust.territory();
    o.salesPerson = cust.store().salesPerson();
    o.priceList = cust.priceList();
    o.paymentTerm = cust.paymentTerm();
    o.currencyCode = cust.currencyCode();
    o.orderChannel = in.orderChannel();
    o.purchaseOrderNumber = in.purchaseOrderNumber();
    o.orderDate = in.orderDate();
    o.dueDate = in.dueDate();
    o.comment = in.comment();
    em.persist(o);

    List<SalesOrderDetailEntity> lines = new ArrayList<>();
    for (LineInput li : in.lines()) {
      SalesOrderDetailEntity line = newLine(o, li, defaultLocation);
      line.lineNumber = lines.size() + 1;
      em.persist(line);
      lines.add(line);
    }
    setTotals(o, lines);
    SalesOrder created = load(o.salesOrderNumber);
    outbox.publish("SalesOrder", o.salesOrderNumber, "SalesOrderCreated", in.orderDate(), created);
    return created;
  }

  /** 税額は税率ごとの合計に対して計算し、端数を切り捨てる。 */
  private static void setTotals(SalesOrderHeaderEntity o, List<SalesOrderDetailEntity> lines) {
    int minor = BusinessCalendar.minorUnit(o.currencyCode);
    Map<BigDecimal, BigDecimal> taxable = new TreeMap<>();
    lines.forEach(l -> taxable.merge(l.taxRate, l.lineTotal, BigDecimal::add));
    o.subTotal = taxable.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    o.taxAmt =
        taxable.entrySet().stream()
            .map(e -> Money.tax(e.getValue(), e.getKey(), minor))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    o.totalDue = o.subTotal.add(o.taxAmt);
  }

  private SalesOrderDetailEntity newLine(
      SalesOrderHeaderEntity o, LineInput li, LocationEntity defaultLocation) {
    ProductEntity prod = sellableProduct(li.productNumber(), o.orderDate);
    BigDecimal qty = Money.required("quantity", li.quantity());
    if (qty.signum() <= 0) throw ApiException.badRequest("quantity must be positive");
    SalesOrderDetailEntity l = new SalesOrderDetailEntity();
    l.salesOrder = o;
    l.product = prod;
    l.unitMeasureCode = prod.unitMeasureCode();
    l.orderQty = qty;
    l.unitListPrice =
        prices
            .findUnitPrice(o.priceList.getId(), prod.getId(), o.orderDate)
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "no-price", "No price for " + li.productNumber() + " on " + o.orderDate));
    l.unitPrice = l.unitListPrice;
    boolean negotiated = li.unitPrice() != null || li.unitPriceDiscount() != null;
    l.specialOffer =
        specialOffers
            .findApplicable(prod.getId(), o.orderDate, qty, negotiated, Limit.of(1))
            .getFirst();
    l.unitPriceDiscount = l.specialOffer.discountPct();
    if (negotiated) {
      if (!mayOverridePrice()) {
        throw ApiException.forbidden(
            "Price override requires sales.manager and scope orders.price_override");
      }
      if (li.unitPrice() != null) l.unitPrice = Money.required("unitPrice", li.unitPrice());
      if (li.unitPriceDiscount() != null)
        l.unitPriceDiscount = Money.required("unitPriceDiscount", li.unitPriceDiscount());
    }
    l.taxCategoryCode =
        o.customer.taxTreatment().equals("EXPORT") ? "EXPORT" : prod.taxCategoryCode();
    l.taxRate = orders.findTaxRate(l.taxCategoryCode, o.orderDate);
    l.lineTotal =
        Money.round(
            qty.multiply(l.unitPrice).multiply(BigDecimal.ONE.subtract(l.unitPriceDiscount)),
            BusinessCalendar.minorUnit(o.currencyCode));
    l.location = li.locationCode() == null ? defaultLocation : refs.location(li.locationCode());
    l.dueDate = li.dueDate() == null ? o.dueDate : li.dueDate();
    return l;
  }

  private ProductEntity sellableProduct(String productNumber, LocalDate orderDate) {
    ProductEntity prod = refs.product(productNumber);
    if (orderDate.isBefore(prod.sellStartDate())
        || (prod.sellEndDate() != null && orderDate.isAfter(prod.sellEndDate()))) {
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

  private AddressEntity address(long storeId, String addressCode, String type) {
    return contactPoints.findAddressesOfType(storeId, type, addressCode, Limit.of(1)).stream()
        .findFirst()
        .orElseThrow(() ->
            ApiException.unprocessable(
                "unknown-reference",
                "No " + type + " address" + (addressCode == null ? "" : " '" + addressCode + "'")));
  }

  /** 西日本は関西から、それ以外 (輸出を含む) は関東から出荷する。 */
  private LocationEntity defaultLocation(AddressEntity shipTo) {
    String area = shipTo.stateProvince().areaName();
    boolean west = area != null && Set.of("近畿", "中国", "四国", "九州・沖縄").contains(area);
    return refs.location(west ? "WH-KANSAI" : "WH-KANTO");
  }

  // ------------------------------------------------------------------ 操作

  /** 与信の使用額 (JPY) = 売掛金の残高 + 出荷済みで未請求の金額 (出荷日の税率) + 受注残 (受注日の税率)。すべて税込。 */
  private BigDecimal exposureJpy(long customerId) {
    return jdbc.sql(
            """
            SELECT
              COALESCE((SELECT sum((i.total_due - COALESCE((SELECT sum(a.applied_amount) FROM ar.receipt_application a
                                                               WHERE a.invoice_id = i.invoice_id), 0)) * i.exchange_rate_to_jpy)
                        FROM billing.invoice_header i WHERE i.customer_id = :c AND i.status = 'ISSUED'), 0)
            + COALESCE((SELECT sum(sl.quantity * l.unit_price * (1 - l.unit_price_discount) * (1 + tr.tax_rate) * o.exchange_rate_to_jpy)
                        FROM fulfillment.shipment_detail sl
                        JOIN fulfillment.shipment_header s ON s.shipment_id = sl.shipment_id
                        JOIN sales.sales_order_detail l ON l.sales_order_detail_id = sl.sales_order_detail_id
                        JOIN sales.sales_tax_rate tr ON tr.tax_category_code = l.tax_category_code
                          AND tr.start_date <= s.ship_date AND (tr.end_date IS NULL OR tr.end_date >= s.ship_date)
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
      SalesOrderHeaderEntity o = lock(salesOrderNumber, expectedVersion);
      if (!o.status.equals("DRAFT"))
        throw ApiException.invalidState("Only DRAFT orders can be confirmed");
      CustomerEntity cust = o.customer;
      BigDecimal exposure = exposureJpy(cust.getId());
      BigDecimal thisOrder =
          o.totalDue.multiply(o.exchangeRateToJpy).setScale(0, RoundingMode.HALF_UP);
      boolean hold =
          !cust.creditStatus().equals("ACTIVE")
              || exposure.add(thisOrder).compareTo(cust.creditLimitJpy()) > 0;
      o.status = hold ? "CREDIT_HOLD" : "CONFIRMED";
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
                o.customer.accountNumber(),
                "creditLimitJpy",
                Money.str(cust.creditLimitJpy()),
                "creditStatus",
                cust.creditStatus(),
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
                o.customer.accountNumber(),
                "orderAmountJpy",
                Money.str(thisOrder)));
      }
      return load(salesOrderNumber);
    });
  }

  public SalesOrder releaseCreditHold(String salesOrderNumber, int expectedVersion) {
    CurrentPrincipal p = CurrentPrincipal.get();
    return tx.run(() -> {
      SalesOrderHeaderEntity o = lock(salesOrderNumber, expectedVersion);
      if (!o.status.equals("CREDIT_HOLD"))
        throw ApiException.invalidState("Order is not on credit hold");
      if (o.audit().createdBy().equals(p.name())) {
        throw ApiException.forbidden(
            "Segregation of duties: the order's creator cannot release its credit hold");
      }
      o.status = "CONFIRMED";
      outbox.publish(
          "SalesOrder",
          salesOrderNumber,
          "SalesOrderCreditReleased",
          null,
          Outbox.payload(
              "salesOrderNumber", salesOrderNumber, "accountNumber", o.customer.accountNumber()));
      return load(salesOrderNumber);
    });
  }

  public SalesOrder cancel(String salesOrderNumber, int expectedVersion, String reasonCode) {
    return tx.run(() -> {
      SalesOrderHeaderEntity o = lock(salesOrderNumber, expectedVersion);
      if (!Set.of("DRAFT", "CREDIT_HOLD", "CONFIRMED").contains(o.status)) {
        throw ApiException.invalidState(
            "Only DRAFT, CREDIT_HOLD or CONFIRMED orders can be cancelled");
      }
      jdbc.sql(
              """
              UPDATE fulfillment.shipment_header SET status = 'CANCELLED'
              WHERE sales_order_id = :id AND status IN ('PLANNED', 'PICKED')
              """)
          .param("id", o.id)
          .update();
      orders.cancelLines(o.id);
      o.status = "CANCELLED";
      o.cancelReasonCode = reasonCode;
      outbox.publish(
          "SalesOrder",
          salesOrderNumber,
          "SalesOrderCancelled",
          null,
          Outbox.payload(
              "salesOrderNumber",
              salesOrderNumber,
              "accountNumber",
              o.customer.accountNumber(),
              "reasonCode",
              reasonCode));
      return load(salesOrderNumber);
    });
  }
}
