package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.CurrentPrincipal;
import com.awj.o2c.common.DataScope;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.DocumentNumbers;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.common.Roles;
import com.awj.o2c.person.Address;
import com.awj.o2c.production.Location;
import com.awj.o2c.production.Product;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SalesOrderService {
  private static final Set<String> WESTERN_AREAS = Set.of("近畿", "中国", "四国", "九州・沖縄");

  private static final Filter<SalesOrder> FILTER =
      new Filter<SalesOrder>()
          .updateTime()
          .equal(
              "customer", "customer.accountNumber", v -> ResourceType.CUSTOMER.idOf(v, "customer"))
          .equal("state", "status", SalesOrderStatus::valueOf)
          .compare("orderDate", "orderDate", LocalDate::parse);

  private final SalesOrderRepository orders;
  private final CreditExposureRepository credit;
  private final PriceListItemRepository prices;
  private final SpecialOfferRepository specialOffers;
  private final SalesTaxRateRepository taxRates;
  private final CurrencyRateService currencyRates;
  private final References references;
  private final DataScope scope;

  public SalesOrderService(
      SalesOrderRepository orders,
      CreditExposureRepository credit,
      PriceListItemRepository prices,
      SpecialOfferRepository specialOffers,
      SalesTaxRateRepository taxRates,
      CurrencyRateService currencyRates,
      References references,
      DataScope scope) {
    this.orders = orders;
    this.credit = credit;
    this.prices = prices;
    this.specialOffers = specialOffers;
    this.taxRates = taxRates;
    this.currencyRates = currencyRates;
    this.references = references;
    this.scope = scope;
  }

  // ------------------------------------------------------------------ 参照

  private SalesOrder visible(Optional<SalesOrder> found, String salesOrderNumber) {
    SalesOrder order =
        found.orElseThrow(() -> ApiException.notFound("Sales order", salesOrderNumber));
    scope.assertVisible(order.getTerritory(), "Sales order", salesOrderNumber);
    return order;
  }

  private SalesOrder find(String salesOrderNumber) {
    return visible(orders.findBySalesOrderNumber(salesOrderNumber), salesOrderNumber);
  }

  public SalesOrderResponse get(String salesOrderNumber) {
    return SalesOrderResponse.of(find(salesOrderNumber));
  }

  public Page<SalesOrderResponse> list(PageRequest page) {
    return orders.findPage(
        ResourceType.SALES_ORDER,
        scope.<SalesOrder>visible("territory").and(FILTER.parse(page.filter())),
        page,
        "salesOrderNumber",
        SalesOrder::getSalesOrderNumber,
        SalesOrderResponse::of);
  }

  // ------------------------------------------------------------------ 作成

  @Transactional
  public SalesOrderResponse create(SalesOrderInput in) {
    Customer customer =
        references.byName(Customer.class, ResourceType.CUSTOMER, in.customer(), "customer");
    scope.assertVisible(customer.getTerritory(), "Customer", customer.getAccountNumber());
    customer.assertCanOrder();
    Address billTo = address(customer, "Billing", in.billingAddressCode());
    Address shipTo = address(customer, "Shipping", in.shippingAddressCode());
    TransactionCurrency currency =
        currencyRates.transactionCurrency(customer.getCurrency(), in.orderDate());
    SalesOrder order =
        new SalesOrder(
            DocumentNumbers.format("SO", in.orderDate(), orders.nextNumber()),
            customer,
            billTo,
            shipTo,
            currency,
            in);
    TaxTable taxes = taxRates.taxTable();
    in.lines().forEach(line -> addLine(order, line, taxes));
    return SalesOrderResponse.of(orders.saveAndFlush(order));
  }

  private void addLine(SalesOrder order, SalesOrderInput.Line line, TaxTable taxes) {
    LocalDate orderDate = order.getOrderDate();
    Product product =
        references.byName(Product.class, ResourceType.PRODUCT, line.product(), "product");
    if (!product.isSellableOn(orderDate)) {
      throw ApiException.unprocessable(
          "not-sellable", line.product() + " is not sellable on " + orderDate);
    }
    BigDecimal quantity = Decimals.positive("quantity", line.quantity());
    order.addLine(
        product,
        location(order, line.location()),
        quantity,
        price(order, product, quantity, line),
        taxes.rateOn(order.getCustomer().taxCategoryOf(product), orderDate),
        line.dueDate());
  }

  /** 価格表の価格に、最も有利な特売を適用する。交渉した価格には特売を適用しない。 */
  private LinePrice price(
      SalesOrder order, Product product, BigDecimal quantity, SalesOrderInput.Line line) {
    LocalDate orderDate = order.getOrderDate();
    BigDecimal listPrice =
        prices
            .findEffective(order.getPriceList(), product, orderDate)
            .map(PriceListItem::getUnitPrice)
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "no-price", "No price for " + line.product() + " on " + orderDate));
    if (!line.isNegotiated()) {
      SpecialOffer offer =
          specialOffers.findApplicable(product, orderDate, quantity, Limit.of(1)).getFirst();
      return new LinePrice(listPrice, listPrice, offer.getDiscountPct(), offer);
    }
    if (!mayOverridePrice()) {
      throw ApiException.forbidden(
          "Price override requires sales.manager and scope orders.price_override");
    }
    return new LinePrice(
        listPrice,
        line.unitPrice() == null
            ? listPrice
            : Decimals.required(
                "unitPrice", line.unitPrice(), order.getCurrency().getCurrencyCode()),
        line.discountRate() == null
            ? BigDecimal.ZERO
            : Decimals.required("discountRate", line.discountRate()),
        references.byKey(SpecialOffer.class, SpecialOffer.NO_DISCOUNT, "specialOfferCode"));
  }

  private static boolean mayOverridePrice() {
    return CurrentPrincipal.get().hasAnyRole(Roles.SALES_MANAGER, Roles.ADMIN)
        && SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
            .anyMatch(a -> a.getAuthority().equals("SCOPE_orders.price_override"));
  }

  private static Address address(Customer customer, String type, String addressCode) {
    return customer
        .getStore()
        .findAddress(type, addressCode)
        .orElseThrow(() ->
            ApiException.unprocessable(
                "unknown-reference",
                "No " + type + " address" + (addressCode == null ? "" : " '" + addressCode + "'")));
  }

  /** 出荷元。指定がない場合、西日本へは関西から、それ以外 (輸出を含む) へは関東から出荷する。 */
  private Location location(SalesOrder order, String name) {
    if (name != null) {
      return references.byName(Location.class, ResourceType.LOCATION, name, "location");
    }
    String area = order.getShipToAddress().getStateProvince().getAreaName();
    boolean western = area != null && WESTERN_AREAS.contains(area);
    return references.byKey(Location.class, western ? "WH-KANSAI" : "WH-KANTO", "location");
  }

  // ------------------------------------------------------------------ 操作

  @Transactional
  public SalesOrderResponse confirm(String salesOrderNumber, int expectedVersion) {
    SalesOrder order = find(salesOrderNumber);
    ETags.check(expectedVersion, order, "Sales order");
    order.confirm(credit.exposureJpy(order.getCustomer()));
    return SalesOrderResponse.of(orders.saveAndFlush(order));
  }

  @Transactional
  public SalesOrderResponse releaseCreditHold(String salesOrderNumber, int expectedVersion) {
    SalesOrder order = find(salesOrderNumber);
    ETags.check(expectedVersion, order, "Sales order");
    order.releaseCreditHold(CurrentPrincipal.get().name());
    return SalesOrderResponse.of(orders.saveAndFlush(order));
  }

  @Transactional
  public SalesOrderResponse cancel(
      String salesOrderNumber, int expectedVersion, CancelReason reason) {
    SalesOrder order =
        visible(orders.findWithLockBySalesOrderNumber(salesOrderNumber), salesOrderNumber);
    ETags.check(expectedVersion, order, "Sales order");
    order.cancel(reason);
    return SalesOrderResponse.of(orders.saveAndFlush(order));
  }
}
