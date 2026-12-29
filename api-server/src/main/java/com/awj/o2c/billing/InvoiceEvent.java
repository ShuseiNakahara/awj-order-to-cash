package com.awj.o2c.billing;

import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;

interface InvoiceEvent extends DomainEvent {
  Invoice invoice();

  @Override
  default String aggregateType() {
    return "Invoice";
  }

  @Override
  default String aggregateId() {
    return invoice().getInvoiceNumber();
  }

  @Override
  default LocalDate businessDate() {
    return invoice().getInvoiceDate();
  }

  @Override
  default Object payload() {
    Invoice i = invoice();
    return DomainEvent.fields(
        "invoiceNumber",
        i.getInvoiceNumber(),
        "invoiceType",
        i.getInvoiceType(),
        "accountNumber",
        i.getCustomer().getAccountNumber(),
        "invoiceDate",
        i.getInvoiceDate(),
        "dueDate",
        i.getDueDate(),
        "currencyCode",
        i.getCurrency().getCurrencyCode(),
        "totalDue",
        Decimals.str(i.getTotals().totalDue()));
  }

  record InvoiceIssued(Invoice invoice) implements InvoiceEvent {}

  record CreditMemoIssued(Invoice invoice) implements InvoiceEvent {}
}
