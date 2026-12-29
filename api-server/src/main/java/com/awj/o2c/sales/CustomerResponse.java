package com.awj.o2c.sales;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record CustomerResponse(
    String name,
    String title,
    String titleKana,
    String corporateNumber,
    CustomerSegment customerSegment,
    String parentCustomer,
    String salesTerritory,
    String salesEmployee,
    String priceList,
    String paymentTermCode,
    String currencyCode,
    TaxTreatment taxTreatment,
    Money creditLimit,
    CreditStatus creditState,
    InvoiceDeliveryMethod invoiceDeliveryMethod,
    LocalDate onboardDate,
    boolean active,
    List<String> payerAliases,
    List<CustomerAddress> addresses,
    List<CustomerContact> contacts,
    @JsonUnwrapped Audit audit) {

  static CustomerResponse of(Customer c) {
    Store s = c.getStore();
    return new CustomerResponse(
        ResourceType.CUSTOMER.nameOf(c.getAccountNumber()),
        s.getName(),
        s.getNameKana(),
        s.getCorporateNumber(),
        s.getCustomerSegment(),
        c.getParentCustomer() == null
            ? null
            : ResourceType.CUSTOMER.nameOf(c.getParentCustomer().getAccountNumber()),
        ResourceType.SALES_TERRITORY.nameOf(c.getTerritory().getTerritoryCode()),
        s.getSalesPerson() == null
            ? null
            : ResourceType.EMPLOYEE.nameOf(s.getSalesPerson().getEmployeeNumber()),
        ResourceType.PRICE_LIST.nameOf(c.getPriceList().getPriceListCode()),
        c.getPaymentTerm().getPaymentTermCode(),
        c.getCurrency().getCurrencyCode(),
        c.getTaxTreatment(),
        Money.yen(c.getCreditLimitJpy()),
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
