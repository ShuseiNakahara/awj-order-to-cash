package com.awj.o2c.sales;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimals;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record SalesOrderResponse(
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
    OrderChannel orderChannel,
    String purchaseOrderNumber,
    LocalDate orderDate,
    LocalDate dueDate,
    SalesOrderStatus status,
    CancelReason cancelReasonCode,
    String subTotal,
    String taxAmt,
    String totalDue,
    List<Line> lines,
    @JsonUnwrapped Audit audit) {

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
      TaxCategory taxCategoryCode,
      String taxRate,
      SalesOrderLineStatus lineStatus) {

    static Line of(SalesOrderDetail l) {
      return new Line(
          l.getLineNumber(),
          l.getProduct().getProductNumber(),
          l.getLocation().getLocationCode(),
          Decimals.str(l.getOrderQty()),
          Decimals.str(l.getShippedQty()),
          Decimals.str(l.getCancelledQty()),
          Decimals.str(l.getUnitListPrice()),
          Decimals.str(l.getUnitPrice()),
          l.getSpecialOffer().getSpecialOfferCode(),
          Decimals.str(l.getUnitPriceDiscount()),
          Decimals.str(l.getLineTotal()),
          l.getTaxCategory(),
          Decimals.str(l.getTaxRate()),
          l.getLineStatus());
    }
  }

  static SalesOrderResponse of(SalesOrder o) {
    return new SalesOrderResponse(
        o.getSalesOrderNumber(),
        o.getCustomer().getAccountNumber(),
        o.getBillToAddress().getAddressCode(),
        o.getShipToAddress().getAddressCode(),
        o.getTerritory().getTerritoryCode(),
        o.getSalesPerson() == null ? null : o.getSalesPerson().getEmployeeNumber(),
        o.getPriceList().getPriceListCode(),
        o.getPaymentTerm().getPaymentTermCode(),
        o.getCurrency().getCurrencyCode(),
        Decimals.str(o.getTransactionCurrency().exchangeRateToJpy()),
        o.getOrderChannel(),
        o.getPurchaseOrderNumber(),
        o.getOrderDate(),
        o.getDueDate(),
        o.getStatus(),
        o.getCancelReason(),
        Decimals.str(o.getTotals().subTotal()),
        Decimals.str(o.getTotals().taxAmt()),
        Decimals.str(o.getTotals().totalDue()),
        o.getLines().stream().map(Line::of).toList(),
        Audit.of(o));
  }
}
