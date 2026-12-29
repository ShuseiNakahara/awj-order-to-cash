package com.awj.o2c.receivables;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimals;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ReceiptResponse(
    String receiptNumber,
    LocalDate receiptDate,
    PaymentMethod paymentMethod,
    String bankAccountCode,
    String bankStatementRef,
    String payerName,
    String accountNumber,
    String currencyCode,
    String amount,
    String unappliedAmount,
    ReceiptStatus status,
    List<Application> applications,
    @JsonUnwrapped Audit audit) {

  public record Application(
      long applicationId,
      String invoiceNumber,
      ApplicationType applicationType,
      String appliedAmount,
      LocalDate appliedDate,
      Long reversesApplicationId,
      Instant createdAt,
      String createdBy) {
    static Application of(ReceiptApplication a) {
      return new Application(
          a.getId(),
          a.getInvoice() == null ? null : a.getInvoice().getInvoiceNumber(),
          a.getApplicationType(),
          Decimals.str(a.getAppliedAmount()),
          a.getAppliedDate(),
          a.getReversesApplication() == null ? null : a.getReversesApplication().getId(),
          a.getCreatedAt(),
          a.getCreatedBy());
    }
  }

  static ReceiptResponse of(Receipt r) {
    return new ReceiptResponse(
        r.getReceiptNumber(),
        r.getReceiptDate(),
        r.getPaymentMethod(),
        r.getBankAccountCode(),
        r.getBankStatementRef(),
        r.getPayerName(),
        r.getCustomer() == null ? null : r.getCustomer().getAccountNumber(),
        r.getCurrency().getCurrencyCode(),
        Decimals.str(r.getAmount()),
        Decimals.str(r.getUnappliedAmount()),
        r.getStatus(),
        r.getApplications().stream().map(Application::of).toList(),
        Audit.of(r));
  }
}
