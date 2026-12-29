package com.awj.o2c.sales;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record SalesOrderResponse(
    String name,
    String customer,
    String billingAddressCode,
    String shippingAddressCode,
    String salesTerritory,
    String salesEmployee,
    String priceList,
    String paymentTermCode,
    Decimal jpyExchangeRate,
    OrderChannel orderChannel,
    String purchaseOrderNumber,
    LocalDate orderDate,
    LocalDate dueDate,
    String comment,
    SalesOrderStatus state,
    CancelReason cancelReasonCode,
    Money subtotal,
    Money taxAmount,
    Money totalDue,
    List<Line> lines,
    @JsonUnwrapped Audit audit) {

  public record Line(
      int lineNumber,
      String product,
      String location,
      Decimal quantity,
      Decimal shippedQuantity,
      Decimal cancelledQuantity,
      Money unitListPrice,
      Money unitPrice,
      String specialOffer,
      Decimal discountRate,
      Money lineTotal,
      TaxCategory taxCategoryCode,
      Decimal taxRate,
      LocalDate dueDate,
      SalesOrderLineStatus state) {

    static Line of(SalesOrderDetail l, String currencyCode) {
      return new Line(
          l.getLineNumber(),
          ResourceType.PRODUCT.nameOf(l.getProduct().getProductNumber()),
          ResourceType.LOCATION.nameOf(l.getLocation().getLocationCode()),
          Decimal.of(l.getOrderQty()),
          Decimal.of(l.getShippedQty()),
          Decimal.of(l.getCancelledQty()),
          Money.of(l.getUnitListPrice(), currencyCode),
          Money.of(l.getUnitPrice(), currencyCode),
          ResourceType.SPECIAL_OFFER.nameOf(l.getSpecialOffer().getSpecialOfferCode()),
          Decimal.of(l.getUnitPriceDiscount()),
          Money.of(l.getLineTotal(), currencyCode),
          l.getTaxCategory(),
          Decimal.of(l.getTaxRate()),
          l.getDueDate(),
          l.getLineStatus());
    }
  }

  static SalesOrderResponse of(SalesOrder o) {
    String currencyCode = o.getCurrency().getCurrencyCode();
    return new SalesOrderResponse(
        ResourceType.SALES_ORDER.nameOf(o.getSalesOrderNumber()),
        ResourceType.CUSTOMER.nameOf(o.getCustomer().getAccountNumber()),
        o.getBillToAddress().getAddressCode(),
        o.getShipToAddress().getAddressCode(),
        ResourceType.SALES_TERRITORY.nameOf(o.getTerritory().getTerritoryCode()),
        o.getSalesPerson() == null
            ? null
            : ResourceType.EMPLOYEE.nameOf(o.getSalesPerson().getEmployeeNumber()),
        ResourceType.PRICE_LIST.nameOf(o.getPriceList().getPriceListCode()),
        o.getPaymentTerm().getPaymentTermCode(),
        Decimal.of(o.getTransactionCurrency().exchangeRateToJpy()),
        o.getOrderChannel(),
        o.getPurchaseOrderNumber(),
        o.getOrderDate(),
        o.getDueDate(),
        o.getComment(),
        o.getStatus(),
        o.getCancelReason(),
        Money.of(o.getTotals().subTotal(), currencyCode),
        Money.of(o.getTotals().taxAmt(), currencyCode),
        Money.of(o.getTotals().totalDue(), currencyCode),
        o.getLines().stream().map(l -> Line.of(l, currencyCode)).toList(),
        Audit.of(o));
  }
}
