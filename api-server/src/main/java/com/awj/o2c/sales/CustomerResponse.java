package com.awj.o2c.sales;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimals;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record CustomerResponse(
    String accountNumber,
    String name,
    String nameKana,
    String corporateNumber,
    CustomerSegment customerSegment,
    String parentAccountNumber,
    String territoryCode,
    String salesPersonNumber,
    String priceListCode,
    String paymentTermCode,
    String currencyCode,
    TaxTreatment taxTreatment,
    String creditLimitJpy,
    CreditStatus creditStatus,
    InvoiceDeliveryMethod invoiceDeliveryMethod,
    LocalDate onboardedOn,
    boolean isActive,
    List<String> payerAliases,
    List<CustomerAddress> addresses,
    List<CustomerContact> contacts,
    @JsonUnwrapped Audit audit) {

  static CustomerResponse of(Customer c) {
    Store s = c.getStore();
    return new CustomerResponse(
        c.getAccountNumber(),
        s.getName(),
        s.getNameKana(),
        s.getCorporateNumber(),
        s.getCustomerSegment(),
        c.getParentCustomer() == null ? null : c.getParentCustomer().getAccountNumber(),
        c.getTerritory().getTerritoryCode(),
        s.getSalesPerson() == null ? null : s.getSalesPerson().getEmployeeNumber(),
        c.getPriceList().getPriceListCode(),
        c.getPaymentTerm().getPaymentTermCode(),
        c.getCurrency().getCurrencyCode(),
        c.getTaxTreatment(),
        Decimals.str(c.getCreditLimitJpy()),
        c.getCreditStatus(),
        c.getInvoiceDeliveryMethod(),
        c.getOnboardedOn(),
        c.isActive(),
        c.getPayerAliases(),
        CustomerAddress.of(s),
        s.getContacts().stream().map(CustomerContact::of).toList(),
        Audit.of(c));
  }
}
