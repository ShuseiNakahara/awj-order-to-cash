package com.awj.o2c.billing;

import com.awj.o2c.common.DomainEvent;
import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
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
        "invoice",
        ResourceType.INVOICE.nameOf(i.getInvoiceNumber()),
        "invoiceType",
        i.getInvoiceType(),
        "customer",
        ResourceType.CUSTOMER.nameOf(i.getCustomer().getAccountNumber()),
        "invoiceDate",
        i.getInvoiceDate(),
        "dueDate",
        i.getDueDate(),
        "totalDue",
        Money.of(i.getTotals().totalDue(), i.getCurrency().getCurrencyCode()));
  }

  record InvoiceIssued(Invoice invoice) implements InvoiceEvent {}

  record CreditMemoIssued(Invoice invoice) implements InvoiceEvent {}
}
