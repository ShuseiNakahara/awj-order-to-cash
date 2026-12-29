package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.CurrentPrincipal;
import com.awj.o2c.common.DataScope;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.EnumNames;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.MergePatch;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.common.Roles;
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
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.ObjectNode;

@Service
@Transactional(readOnly = true)
public class CustomerService {
  private static final Filter<Customer> FILTER =
      new Filter<Customer>()
          .updateTime()
          .equal(
              "salesTerritory",
              "territory.territoryCode",
              v -> ResourceType.SALES_TERRITORY.idOf(v, "salesTerritory"));

  private final CustomerRepository customers;
  private final AddressRepository addresses;
  private final PersonRepository people;
  private final StateProvinceRepository stateProvinces;
  private final SalesPersonRepository salesPeople;
  private final References references;
  private final DataScope scope;
  private final MergePatch mergePatch;

  public CustomerService(
      CustomerRepository customers,
      AddressRepository addresses,
      PersonRepository people,
      StateProvinceRepository stateProvinces,
      SalesPersonRepository salesPeople,
      References references,
      DataScope scope,
      MergePatch mergePatch) {
    this.customers = customers;
    this.addresses = addresses;
    this.people = people;
    this.stateProvinces = stateProvinces;
    this.salesPeople = salesPeople;
    this.references = references;
    this.scope = scope;
    this.mergePatch = mergePatch;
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

  public Page<CustomerResponse> list(PageRequest page) {
    return customers.findPage(
        ResourceType.CUSTOMER,
        scope.<Customer>visible("territory").and(FILTER.parse(page.filter())),
        page,
        "accountNumber",
        Customer::getAccountNumber,
        CustomerResponse::of);
  }

  // ------------------------------------------------------------------ 作成

  @Transactional
  public CustomerResponse create(String customerId, CustomerInput in) {
    BigDecimal creditLimit =
        in.creditLimit() == null
            ? BigDecimal.ZERO
            : Decimals.parse("creditLimit", in.creditLimit(), Currency.JPY);
    if (creditLimit.signum() != 0
        && !CurrentPrincipal.get().hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
      throw ApiException.forbidden("Only credit.controller may set creditLimit");
    }
    Customer.Terms terms =
        new Customer.Terms(
            salesTerritory(in.salesTerritory()),
            priceList(in.priceList()),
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
            ResourceType.newId("customerId", customerId),
            newStore(in),
            references.byName(
                Customer.class, ResourceType.CUSTOMER, in.parentCustomer(), "parentCustomer"),
            terms,
            in.onboardDate() == null ? BusinessCalendar.today() : in.onboardDate(),
            !Boolean.FALSE.equals(in.active()));
    in.payerAliases().forEach(customer::addPayerAlias);
    return CustomerResponse.of(customers.saveAndFlush(customer));
  }

  private Store newStore(CustomerInput in) {
    if (!Set.of("BILLING", "SHIPPING")
        .equals(
            in.addresses().stream()
                .flatMap(a -> a.addressTypes().stream())
                .collect(Collectors.toSet()))) {
      throw ApiException.unprocessable(
          "addresses", "A customer needs at least one BILLING and one SHIPPING address");
    }
    Store store =
        new Store(
            in.title(),
            in.titleKana(),
            in.corporateNumber(),
            CustomerSegment.valueOf(in.customerSegment()),
            salesPerson(in.salesEmployee()));
    in.addresses().forEach(a -> addAddress(store, a));
    in.contacts().forEach(c -> addContact(store, c));
    return store;
  }

  private void addAddress(Store store, CustomerAddress in) {
    Address address =
        addresses.save(
            new Address(
                in.addressCode(),
                in.addressee(),
                in.postalCode(),
                stateProvince(in.stateProvince()),
                in.city(),
                in.addressLine1(),
                in.addressLine2()));
    in.addressTypes().stream()
        .distinct()
        .forEach(type ->
            store.addAddress(
                address,
                references.byKey(AddressType.class, EnumNames.toDatabase(type), "addressTypes")));
  }

  private void addContact(Store store, CustomerContact in) {
    ContactType type =
        references.byKey(ContactType.class, EnumNames.toDatabase(in.contactType()), "contactType");
    Person person = new Person(PersonType.SC, in.familyName(), in.givenName());
    if (in.emailAddress() != null) person.addEmailAddress(in.emailAddress());
    if (in.phoneNumber() != null) {
      person.addPhone(
          in.phoneNumber(), references.byKey(PhoneNumberType.class, "Work", "phoneNumberType"));
    }
    store.addContact(people.save(person), type);
  }

  private StateProvince stateProvince(String name) {
    return stateProvinces
        .findByKey(ResourceType.STATE_PROVINCE.idOf(name, "stateProvince"))
        .orElseThrow(() -> ApiException.unknownReference("stateProvince", name));
  }

  private SalesTerritory salesTerritory(String name) {
    return references.byName(
        SalesTerritory.class, ResourceType.SALES_TERRITORY, name, "salesTerritory");
  }

  private PriceList priceList(String name) {
    return references.byName(PriceList.class, ResourceType.PRICE_LIST, name, "priceList");
  }

  private SalesPerson salesPerson(String name) {
    if (name == null) return null;
    return salesPeople
        .findByEmployeeNumber(ResourceType.EMPLOYEE.idOf(name, "salesEmployee"))
        .orElseThrow(() -> ApiException.unknownReference("salesEmployee", name));
  }

  // ------------------------------------------------------------------ 変更

  @Transactional
  public CustomerResponse update(String accountNumber, int expectedVersion, ObjectNode patch) {
    Customer customer = find(accountNumber);
    ETags.check(expectedVersion, customer, "Customer");
    CustomerResponse current = CustomerResponse.of(customer);
    CustomerPatch updated = mergePatch.apply(current, patch, CustomerPatch.class, "creditState");
    assertMayChange(current, updated);
    customer.update(
        new Customer.Changes(
            updated.title(),
            salesTerritory(updated.salesTerritory()),
            salesPerson(updated.salesEmployee()),
            priceList(updated.priceList()),
            references.byCode(PaymentTerm.class, updated.paymentTermCode(), "paymentTermCode"),
            Decimals.required("creditLimit", updated.creditLimit(), Currency.JPY),
            updated.active()));
    return CustomerResponse.of(customers.saveAndFlush(customer));
  }

  private static void assertMayChange(CustomerResponse current, CustomerPatch updated) {
    CurrentPrincipal p = CurrentPrincipal.get();
    if (updated.changesCredit(current) && !p.hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
      throw ApiException.forbidden("Only credit.controller may change creditLimit");
    }
    if (updated.changesTerms(current) && !p.hasAnyRole(Roles.SALES_MANAGER, Roles.ADMIN)) {
      throw ApiException.forbidden("Only sales.manager may change commercial attributes");
    }
  }

  @Transactional
  public CustomerResponse holdCredit(String accountNumber, int expectedVersion) {
    return changeCredit(accountNumber, expectedVersion, Customer::holdCredit);
  }

  @Transactional
  public CustomerResponse blockCredit(String accountNumber, int expectedVersion) {
    return changeCredit(accountNumber, expectedVersion, Customer::blockCredit);
  }

  @Transactional
  public CustomerResponse restoreCredit(String accountNumber, int expectedVersion) {
    return changeCredit(accountNumber, expectedVersion, Customer::restoreCredit);
  }

  private CustomerResponse changeCredit(
      String accountNumber, int expectedVersion, Consumer<Customer> transition) {
    Customer customer = find(accountNumber);
    ETags.check(expectedVersion, customer, "Customer");
    transition.accept(customer);
    return CustomerResponse.of(customers.saveAndFlush(customer));
  }
}
