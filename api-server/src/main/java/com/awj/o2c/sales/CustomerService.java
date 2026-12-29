package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.CurrentPrincipal;
import com.awj.o2c.common.DataScope;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.Roles;
import com.awj.o2c.common.Specs;
import com.awj.o2c.finance.PaymentTerm;
import com.awj.o2c.person.Address;
import com.awj.o2c.person.AddressRepository;
import com.awj.o2c.person.AddressType;
import com.awj.o2c.person.ContactType;
import com.awj.o2c.person.Person;
import com.awj.o2c.person.PersonRepository;
import com.awj.o2c.person.PersonType;
import com.awj.o2c.person.PhoneNumberType;
import com.awj.o2c.person.StateProvince;
import com.awj.o2c.person.StateProvinceRepository;
import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CustomerService {
  private final CustomerRepository customers;
  private final AddressRepository addresses;
  private final PersonRepository people;
  private final StateProvinceRepository stateProvinces;
  private final SalesPersonRepository salesPeople;
  private final References references;
  private final DataScope scope;

  public CustomerService(
      CustomerRepository customers,
      AddressRepository addresses,
      PersonRepository people,
      StateProvinceRepository stateProvinces,
      SalesPersonRepository salesPeople,
      References references,
      DataScope scope) {
    this.customers = customers;
    this.addresses = addresses;
    this.people = people;
    this.stateProvinces = stateProvinces;
    this.salesPeople = salesPeople;
    this.references = references;
    this.scope = scope;
  }

  private Customer find(String accountNumber) {
    Customer customer =
        customers
            .findByAccountNumber(accountNumber)
            .orElseThrow(() -> ApiException.notFound("Customer", accountNumber));
    scope.assertVisible(customer.getTerritory(), "Customer", accountNumber);
    return customer;
  }

  public CustomerResponse get(String accountNumber) {
    return CustomerResponse.of(find(accountNumber));
  }

  public Page<CustomerResponse> list(PageRequest page, String territoryCode) {
    return customers.findPage(
        scope
            .<Customer>visible("territory")
            .and(Specs.equal("territory.territoryCode", territoryCode)),
        page,
        "accountNumber",
        Customer::getAccountNumber,
        CustomerResponse::of);
  }

  // ------------------------------------------------------------------ 作成

  @Transactional
  public CustomerResponse create(CustomerInput in) {
    BigDecimal creditLimit =
        in.creditLimitJpy() == null
            ? BigDecimal.ZERO
            : Decimals.parse("creditLimitJpy", in.creditLimitJpy());
    if (creditLimit.signum() != 0
        && !CurrentPrincipal.get().hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
      throw ApiException.forbidden("Only credit.controller may set creditLimitJpy");
    }
    Customer.Terms terms =
        new Customer.Terms(
            references.byKey(SalesTerritory.class, in.territoryCode(), "territoryCode"),
            references.byKey(PriceList.class, in.priceListCode(), "priceListCode"),
            references.byCode(PaymentTerm.class, in.paymentTermCode(), "paymentTermCode"),
            references.byCode(Currency.class, in.currencyCode(), "currencyCode"),
            in.taxTreatment() == null
                ? TaxTreatment.DOMESTIC
                : TaxTreatment.valueOf(in.taxTreatment()),
            creditLimit,
            in.invoiceDeliveryMethod() == null
                ? InvoiceDeliveryMethod.EMAIL
                : InvoiceDeliveryMethod.valueOf(in.invoiceDeliveryMethod()));
    Customer customer =
        new Customer(
            in.accountNumber(),
            newStore(in),
            in.parentAccountNumber() == null
                ? null
                : references.byKey(Customer.class, in.parentAccountNumber(), "accountNumber"),
            terms,
            in.onboardedOn() == null ? BusinessCalendar.today() : in.onboardedOn());
    in.payerAliases().forEach(customer::addPayerAlias);
    return CustomerResponse.of(customers.saveAndFlush(customer));
  }

  private Store newStore(CustomerInput in) {
    if (!Set.of("Billing", "Shipping")
        .equals(
            in.addresses().stream()
                .flatMap(a -> a.addressTypes().stream())
                .collect(Collectors.toSet()))) {
      throw ApiException.unprocessable(
          "addresses", "A customer needs at least one Billing and one Shipping address");
    }
    Store store =
        new Store(
            in.name(),
            in.nameKana(),
            in.corporateNumber(),
            CustomerSegment.valueOf(in.customerSegment()),
            salesPerson(in.salesPersonNumber()));
    in.addresses().forEach(a -> addAddress(store, a));
    in.contacts().forEach(c -> addContact(store, c));
    return store;
  }

  private void addAddress(Store store, CustomerAddress in) {
    Address address =
        addresses.save(
            new Address(
                in.addressCode(),
                in.addressName(),
                in.postalCode(),
                stateProvince(in.countryRegionCode(), in.stateProvinceCode()),
                in.city(),
                in.addressLine1(),
                in.addressLine2()));
    in.addressTypes().stream()
        .distinct()
        .forEach(type ->
            store.addAddress(address, references.byKey(AddressType.class, type, "addressTypes")));
  }

  private void addContact(Store store, CustomerContact in) {
    ContactType type = references.byKey(ContactType.class, in.contactType(), "contactType");
    Person person = new Person(PersonType.SC, in.lastName(), in.firstName());
    if (in.emailAddress() != null) person.addEmailAddress(in.emailAddress());
    if (in.phoneNumber() != null) {
      person.addPhone(
          in.phoneNumber(), references.byKey(PhoneNumberType.class, "Work", "phoneNumberType"));
    }
    store.addContact(people.save(person), type);
  }

  private StateProvince stateProvince(String countryRegionCode, String stateProvinceCode) {
    return stateProvinces
        .findByCountryRegion_CountryRegionCodeAndStateProvinceCode(
            countryRegionCode, stateProvinceCode)
        .orElseThrow(() ->
            ApiException.unknownReference(
                "state or province", countryRegionCode + "-" + stateProvinceCode));
  }

  private SalesPerson salesPerson(String employeeNumber) {
    if (employeeNumber == null) return null;
    return salesPeople
        .findByEmployeeNumber(employeeNumber)
        .orElseThrow(() -> ApiException.unknownReference("salesPersonNumber", employeeNumber));
  }

  // ------------------------------------------------------------------ 変更

  @Transactional
  public CustomerResponse update(String accountNumber, int expectedVersion, CustomerPatch patch) {
    assertMayChange(patch);
    Customer customer = find(accountNumber);
    ETags.check(expectedVersion, customer, "Customer");
    customer.update(
        new Customer.Changes(
            patch.name(),
            optional(SalesTerritory.class, patch.territoryCode(), "territoryCode"),
            salesPerson(patch.salesPersonNumber()),
            optional(PriceList.class, patch.priceListCode(), "priceListCode"),
            patch.paymentTermCode() == null
                ? null
                : references.byCode(PaymentTerm.class, patch.paymentTermCode(), "paymentTermCode"),
            Decimals.parse("creditLimitJpy", patch.creditLimitJpy()),
            patch.creditStatus() == null ? null : CreditStatus.valueOf(patch.creditStatus()),
            patch.isActive()));
    return CustomerResponse.of(customers.saveAndFlush(customer));
  }

  private <T> T optional(Class<T> type, String key, String field) {
    return key == null ? null : references.byKey(type, key, field);
  }

  private static void assertMayChange(CustomerPatch patch) {
    CurrentPrincipal p = CurrentPrincipal.get();
    if (patch.changesCredit() && !p.hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
      throw ApiException.forbidden(
          "Only credit.controller may change creditLimitJpy or creditStatus");
    }
    if (patch.changesTerms() && !p.hasAnyRole(Roles.SALES_MANAGER, Roles.ADMIN)) {
      throw ApiException.forbidden("Only sales.manager may change commercial attributes");
    }
  }
}
