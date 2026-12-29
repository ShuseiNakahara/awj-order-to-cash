package com.awj.o2c.billing;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.sales.TaxCategory;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record InvoiceResponse(
    String invoiceNumber,
    InvoiceType invoiceType,
    String accountNumber,
    String billingRunNumber,
    String originalInvoiceNumber,
    LocalDate billingPeriodStart,
    LocalDate billingPeriodEnd,
    LocalDate invoiceDate,
    LocalDate dueDate,
    String currencyCode,
    String exchangeRateToJpy,
    String subTotal,
    String taxAmt,
    String totalDue,
    String previousBilledAmount,
    String receivedAmount,
    String carriedForwardAmount,
    InvoiceStatus status,
    String issuerRegistrationNumber,
    List<TaxSummary> taxSummary,
    List<Line> lines,
    @JsonUnwrapped Audit audit) {

  public record TaxSummary(
      TaxCategory taxCategoryCode, String taxRate, String taxableAmount, String taxAmt) {
    static TaxSummary of(InvoiceTaxSummary t) {
      return new TaxSummary(
          t.taxCategory(),
          Decimals.str(t.taxRate()),
          Decimals.str(t.taxableAmount()),
          Decimals.str(t.taxAmt()));
    }
  }

  public record Line(
      int lineNumber,
      InvoiceSourceType sourceType,
      String shipmentNumber,
      String returnNumber,
      String productNumber,
      String description,
      String quantity,
      String unitPrice,
      String lineTotal,
      String taxRate) {
    static Line of(InvoiceDetail d) {
      return new Line(
          d.getLineNumber(),
          d.getSourceType(),
          d.getShipmentDetail() == null
              ? null
              : d.getShipmentDetail().getShipment().getShipmentNumber(),
          d.getSalesReturnDetail() == null
              ? null
              : d.getSalesReturnDetail().getSalesReturn().getReturnNumber(),
          d.getProduct() == null ? null : d.getProduct().getProductNumber(),
          d.getDescription(),
          Decimals.str(d.getQuantity()),
          Decimals.str(d.getUnitPrice()),
          Decimals.str(d.getLineTotal()),
          Decimals.str(d.getTaxRate()));
    }
  }

  static InvoiceResponse of(Invoice i, String issuerRegistrationNumber) {
    return new InvoiceResponse(
        i.getInvoiceNumber(),
        i.getInvoiceType(),
        i.getCustomer().getAccountNumber(),
        i.getBillingRun() == null ? null : i.getBillingRun().getRunNumber(),
        i.getOriginalInvoice() == null ? null : i.getOriginalInvoice().getInvoiceNumber(),
        i.getBillingPeriodStart(),
        i.getBillingPeriodEnd(),
        i.getInvoiceDate(),
        i.getDueDate(),
        i.getCurrency().getCurrencyCode(),
        Decimals.str(i.getTransactionCurrency().exchangeRateToJpy()),
        Decimals.str(i.getTotals().subTotal()),
        Decimals.str(i.getTotals().taxAmt()),
        Decimals.str(i.getTotals().totalDue()),
        Decimals.str(i.getPreviousBilledAmount()),
        Decimals.str(i.getReceivedAmount()),
        Decimals.str(i.getCarriedForwardAmount()),
        i.getStatus(),
        issuerRegistrationNumber,
        i.getTaxSummary().stream().map(TaxSummary::of).toList(),
        i.getLines().stream().map(Line::of).toList(),
        Audit.of(i));
  }
}
