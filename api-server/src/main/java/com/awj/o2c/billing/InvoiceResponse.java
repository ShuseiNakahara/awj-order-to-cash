package com.awj.o2c.billing;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.sales.TaxCategory;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record InvoiceResponse(
    String name,
    InvoiceType invoiceType,
    String customer,
    String billingRun,
    String originalInvoice,
    BillingPeriod billingPeriod,
    LocalDate invoiceDate,
    LocalDate dueDate,
    Decimal jpyExchangeRate,
    Money subtotal,
    Money taxAmount,
    Money totalDue,
    Money previousBilledAmount,
    Money receivedAmount,
    Money carriedForwardAmount,
    InvoiceStatus state,
    String issuerRegistrationNumber,
    List<TaxSummary> taxSummaries,
    List<Line> lines,
    @JsonUnwrapped Audit audit) {

  /** 締め請求の対象期間。 */
  public record BillingPeriod(LocalDate firstDate, LocalDate lastDate) {}

  public record TaxSummary(
      TaxCategory taxCategoryCode, Decimal taxRate, Money taxableAmount, Money taxAmount) {
    static TaxSummary of(InvoiceTaxSummary t, String currencyCode) {
      return new TaxSummary(
          t.taxCategory(),
          Decimal.of(t.taxRate()),
          Money.of(t.taxableAmount(), currencyCode),
          Money.of(t.taxAmt(), currencyCode));
    }
  }

  public record Line(
      int lineNumber,
      InvoiceSourceType sourceType,
      String shipment,
      String salesReturn,
      String product,
      String description,
      Decimal quantity,
      Money unitPrice,
      Money lineTotal,
      Decimal taxRate) {

    static Line of(InvoiceDetail d, String currencyCode) {
      return new Line(
          d.getLineNumber(),
          d.getSourceType(),
          d.getShipmentDetail() == null
              ? null
              : ResourceType.SHIPMENT.nameOf(
                  d.getShipmentDetail().getShipment().getShipmentNumber()),
          d.getSalesReturnDetail() == null
              ? null
              : ResourceType.SALES_RETURN.nameOf(
                  d.getSalesReturnDetail().getSalesReturn().getReturnNumber()),
          d.getProduct() == null
              ? null
              : ResourceType.PRODUCT.nameOf(d.getProduct().getProductNumber()),
          d.getDescription(),
          Decimal.of(d.getQuantity()),
          Money.of(d.getUnitPrice(), currencyCode),
          Money.of(d.getLineTotal(), currencyCode),
          Decimal.of(d.getTaxRate()));
    }
  }

  static InvoiceResponse of(Invoice i, String issuerRegistrationNumber) {
    String currencyCode = i.getCurrency().getCurrencyCode();
    return new InvoiceResponse(
        ResourceType.INVOICE.nameOf(i.getInvoiceNumber()),
        i.getInvoiceType(),
        ResourceType.CUSTOMER.nameOf(i.getCustomer().getAccountNumber()),
        i.getBillingRun() == null
            ? null
            : ResourceType.BILLING_RUN.nameOf(i.getBillingRun().getRunNumber()),
        i.getOriginalInvoice() == null
            ? null
            : ResourceType.INVOICE.nameOf(i.getOriginalInvoice().getInvoiceNumber()),
        i.getBillingPeriodStart() == null
            ? null
            : new BillingPeriod(i.getBillingPeriodStart(), i.getBillingPeriodEnd()),
        i.getInvoiceDate(),
        i.getDueDate(),
        Decimal.of(i.getTransactionCurrency().exchangeRateToJpy()),
        Money.of(i.getTotals().subTotal(), currencyCode),
        Money.of(i.getTotals().taxAmt(), currencyCode),
        Money.of(i.getTotals().totalDue(), currencyCode),
        Money.of(i.getPreviousBilledAmount(), currencyCode),
        Money.of(i.getReceivedAmount(), currencyCode),
        Money.of(i.getCarriedForwardAmount(), currencyCode),
        i.getStatus(),
        issuerRegistrationNumber,
        i.getTaxSummary().stream().map(t -> TaxSummary.of(t, currencyCode)).toList(),
        i.getLines().stream().map(l -> Line.of(l, currencyCode)).toList(),
        Audit.of(i));
  }
}
