package com.awj.o2c.receivables;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ReceiptResponse(
    String name,
    LocalDate receiptDate,
    PaymentMethod paymentMethod,
    String bankAccountCode,
    String bankStatementReference,
    String payer,
    String customer,
    Money amount,
    Money unappliedAmount,
    ReceiptStatus state,
    List<Application> applications,
    @JsonUnwrapped Audit audit) {

  public record Application(
      String applicationId,
      String invoice,
      ApplicationType applicationType,
      Money appliedAmount,
      LocalDate appliedDate,
      String reversedApplicationId,
      Instant createTime,
      String creator) {
    static Application of(ReceiptApplication a) {
      return new Application(
          a.getId().toString(),
          a.getInvoice() == null
              ? null
              : ResourceType.INVOICE.nameOf(a.getInvoice().getInvoiceNumber()),
          a.getApplicationType(),
          Money.of(a.getAppliedAmount(), a.getReceipt().getCurrency().getCurrencyCode()),
          a.getAppliedDate(),
          a.getReversesApplication() == null ? null : a.getReversesApplication().getId().toString(),
          a.getCreatedAt(),
          a.getCreatedBy());
    }
  }

  static ReceiptResponse of(Receipt r) {
    String currencyCode = r.getCurrency().getCurrencyCode();
    return new ReceiptResponse(
        ResourceType.RECEIPT.nameOf(r.getReceiptNumber()),
        r.getReceiptDate(),
        r.getPaymentMethod(),
        r.getBankAccountCode(),
        r.getBankStatementRef(),
        r.getPayerName(),
        r.getCustomer() == null
            ? null
            : ResourceType.CUSTOMER.nameOf(r.getCustomer().getAccountNumber()),
        Money.of(r.getAmount(), currencyCode),
        Money.of(r.getUnappliedAmount(), currencyCode),
        r.getStatus(),
        r.getApplications().stream().map(Application::of).toList(),
        Audit.of(r));
  }
}
