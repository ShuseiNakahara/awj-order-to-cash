package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import com.awj.o2c.person.*;
import com.awj.o2c.receivables.CustomerPayerAliasEntity;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class CustomerService {

  /** 複数の用途に使用する住所は、複数の種類を持つ。addressCode は、すべての得意先を通じて一意である。 */
  public record Address(
      @NotBlank String addressCode,
      @NotEmpty List<@NotNull @Pattern(regexp = "Billing|Shipping") String> addressTypes,
      @NotBlank String addressName,
      String postalCode,
      @NotBlank String countryRegionCode,
      @NotBlank String stateProvinceCode,
      @NotBlank String city,
      @NotBlank String addressLine1,
      String addressLine2) {}

  public record Contact(
      @NotBlank String contactType,
      @NotBlank String lastName,
      @NotBlank String firstName,
      String emailAddress,
      String phoneNumber) {}

  public record CustomerInput(
      @NotBlank String accountNumber,
      @NotBlank String name,
      String nameKana,
      @Pattern(regexp = "[0-9]{13}") String corporateNumber,
      @NotBlank
          @Pattern(
              regexp = "MASS_RETAILER|SPECIALTY_DEALER|ECOMMERCE|CORPORATE|OVERSEAS_DISTRIBUTOR")
          String customerSegment,
      String parentAccountNumber,
      @NotBlank String territoryCode,
      String salesPersonNumber,
      @NotBlank String priceListCode,
      @NotBlank String paymentTermCode,
      @NotBlank @Pattern(regexp = "[A-Z]{3}") String currencyCode,
      @Pattern(regexp = "DOMESTIC|EXPORT") String taxTreatment,
      String creditLimitJpy,
      @Pattern(regexp = "EDI|EMAIL|POST|PORTAL") String invoiceDeliveryMethod,
      LocalDate onboardedOn,
      List<String> payerAliases,
      @NotEmpty List<@Valid Address> addresses,
      List<@Valid Contact> contacts) {}

  public record CustomerPatch(
      String name,
      String territoryCode,
      String salesPersonNumber,
      String priceListCode,
      String paymentTermCode,
      String creditLimitJpy,
      @Pattern(regexp = "ACTIVE|ON_HOLD|BLOCKED") String creditStatus,
      Boolean isActive) {}

  public record Customer(
      String accountNumber,
      String name,
      String nameKana,
      String corporateNumber,
      String customerSegment,
      String parentAccountNumber,
      String territoryCode,
      String salesPersonNumber,
      String priceListCode,
      String paymentTermCode,
      String currencyCode,
      String taxTreatment,
      String creditLimitJpy,
      String creditStatus,
      String invoiceDeliveryMethod,
      LocalDate onboardedOn,
      boolean isActive,
      List<String> payerAliases,
      List<Address> addresses,
      List<Contact> contacts,
      @JsonUnwrapped Audit audit) {}

  private static final String SELECT =
      """
      SELECT c.account_number
      FROM sales.customer c
      JOIN sales.sales_territory t ON t.territory_id = c.territory_id
      """;

  private final JdbcClient jdbc;
  private final EntityManager em;
  private final CustomerRepository customers;
  private final ContactPointRepository contactPoints;
  private final Tx tx;
  private final Refs refs;
  private final DataScope scope;
  private final Outbox outbox;

  public CustomerService(
      JdbcClient jdbc,
      EntityManager em,
      CustomerRepository customers,
      ContactPointRepository contactPoints,
      Tx tx,
      Refs refs,
      DataScope scope,
      Outbox outbox) {
    this.jdbc = jdbc;
    this.em = em;
    this.customers = customers;
    this.contactPoints = contactPoints;
    this.tx = tx;
    this.refs = refs;
    this.scope = scope;
    this.outbox = outbox;
  }

  private static Customer customer(
      CustomerEntity c,
      List<String> payerAliases,
      List<Address> addresses,
      List<Contact> contacts) {
    StoreEntity s = c.store;
    return new Customer(
        c.accountNumber,
        s.name(),
        s.nameKana(),
        s.corporateNumber(),
        s.customerSegment(),
        c.parentCustomer == null ? null : c.parentCustomer.accountNumber(),
        c.territory.territoryCode(),
        s.salesPerson() == null ? null : s.salesPerson().employee().employeeNumber(),
        c.priceList.priceListCode(),
        c.paymentTerm.paymentTermCode(),
        c.currencyCode,
        c.taxTreatment,
        Money.str(c.creditLimitJpy),
        c.creditStatus,
        c.invoiceDeliveryMethod,
        c.onboardedOn,
        c.active,
        payerAliases,
        addresses,
        contacts,
        c.audit());
  }

  /** 住所と種類の組を、住所ごとにまとめる。 */
  private static List<Address> addresses(List<BusinessEntityAddressEntity> links) {
    Map<AddressEntity, List<String>> types =
        links.stream()
            .collect(
                Collectors.groupingBy(
                    BusinessEntityAddressEntity::address,
                    LinkedHashMap::new,
                    Collectors.mapping(l -> l.addressType().name(), Collectors.toList())));
    return types.entrySet().stream()
        .map(e -> {
          AddressEntity a = e.getKey();
          return new Address(
              a.addressCode(),
              e.getValue(),
              a.addressName(),
              a.postalCode(),
              a.stateProvince().countryRegionCode(),
              a.stateProvince().stateProvinceCode(),
              a.city(),
              a.addressLine1(),
              a.addressLine2());
        })
        .toList();
  }

  private static Contact contact(BusinessEntityContactEntity c) {
    PersonEntity p = c.person();
    return new Contact(
        c.contactType().name(),
        p.lastName(),
        p.firstName(),
        p.emailAddresses().stream().map(EmailAddressEntity::emailAddress).findFirst().orElse(null),
        p.phones().stream().map(PersonPhoneEntity::phoneNumber).findFirst().orElse(null));
  }

  private List<Customer> withChildren(List<CustomerEntity> rows) {
    if (rows.isEmpty()) return List.of();
    List<Long> storeIds = rows.stream().map(c -> c.store.getId()).toList();
    Map<Long, List<BusinessEntityAddressEntity>> addresses =
        contactPoints.findAddresses(storeIds).stream()
            .collect(Collectors.groupingBy(a -> a.businessEntity().getId()));
    Map<Long, List<BusinessEntityContactEntity>> contacts =
        contactPoints.findContacts(storeIds).stream()
            .collect(Collectors.groupingBy(c -> c.businessEntity().getId()));
    Map<Long, List<CustomerPayerAliasEntity>> aliases =
        customers.findPayerAliases(rows.stream().map(c -> c.id).toList()).stream()
            .collect(Collectors.groupingBy(a -> a.customer().getId()));
    return rows.stream()
        .map(c ->
            customer(
                c,
                aliases.getOrDefault(c.id, List.of()).stream()
                    .map(CustomerPayerAliasEntity::payerName)
                    .toList(),
                addresses(addresses.getOrDefault(c.store.getId(), List.of())),
                contacts.getOrDefault(c.store.getId(), List.of()).stream()
                    .map(CustomerService::contact)
                    .toList()))
        .toList();
  }

  public Page<Customer> list(
      OffsetDateTime since, String cursor, Integer limitParam, String territoryCode) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<String> keys =
          jdbc.sql(
                  SELECT
                      + "WHERE"
                      + Cursor.where("c", "account_number")
                      + """
                      AND (CAST(:terr AS text) IS NULL OR t.territory_code = CAST(:terr AS text))
                      AND\
                      """
                      + DataScope.predicate("c.territory_id", visible)
                      + """
                      ORDER BY c.updated_at, c.account_number LIMIT :lim
                      """)
              .params(Cursor.params(since, c))
              .param("terr", territoryCode)
              .param("scopeTerritories", DataScope.array(visible))
              .param("lim", limit + 1)
              .query(String.class)
              .list();
      List<Customer> items =
          withChildren(
              keys.stream().map(k -> customers.findByAccountNumber(k).orElseThrow()).toList());
      return Page.of(items, limit, x -> x.audit().updatedAt(), Customer::accountNumber);
    });
  }

  public Customer get(String code) {
    return tx.read(() -> load(code, true));
  }

  private Customer load(String code, boolean checkScope) {
    tx.sync();
    CustomerEntity c =
        customers
            .findByAccountNumber(code)
            .orElseThrow(() -> ApiException.notFound("Customer", code));
    if (checkScope) scope.assertVisible(c.territory.getId(), "Customer", code);
    return withChildren(List.of(c)).getFirst();
  }

  public Customer create(CustomerInput in) {
    CurrentPrincipal p = CurrentPrincipal.get();
    BigDecimal creditLimit = Money.parse("creditLimitJpy", in.creditLimitJpy());
    if (creditLimit != null
        && creditLimit.signum() != 0
        && !p.hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
      throw ApiException.forbidden("Only credit.controller may set creditLimitJpy");
    }
    CustomerEntity c = new CustomerEntity();
    c.accountNumber = in.accountNumber();
    c.territory = refs.territory(in.territoryCode());
    SalesPersonEntity salesPerson = refs.salesPersonOrNull(in.salesPersonNumber());
    c.priceList = refs.priceList(in.priceListCode());
    c.paymentTerm = refs.paymentTerm(in.paymentTermCode());
    refs.currency(in.currencyCode());
    c.currencyCode = in.currencyCode();
    c.parentCustomer =
        in.parentAccountNumber() == null ? null : refs.customer(in.parentAccountNumber());
    c.taxTreatment = in.taxTreatment();
    c.creditLimitJpy = creditLimit;
    c.invoiceDeliveryMethod = in.invoiceDeliveryMethod();
    c.onboardedOn = in.onboardedOn() == null ? BusinessCalendar.today() : in.onboardedOn();
    if (!Set.of("Billing", "Shipping")
        .equals(
            in.addresses().stream()
                .flatMap(a -> a.addressTypes().stream())
                .collect(Collectors.toSet()))) {
      throw ApiException.unprocessable(
          "addresses", "A customer needs at least one Billing and one Shipping address");
    }
    BusinessEntityEntity businessEntity = newBusinessEntity();
    StoreEntity store = new StoreEntity();
    store.businessEntity = businessEntity;
    store.name = in.name();
    store.nameKana = in.nameKana();
    store.corporateNumber = in.corporateNumber();
    store.customerSegment = in.customerSegment();
    store.salesPerson = salesPerson;
    em.persist(store);
    c.store = store;
    em.persist(c);
    in.addresses().forEach(a -> addAddress(businessEntity, a));
    Optional.ofNullable(in.contacts())
        .orElse(List.of())
        .forEach(contact -> addContact(businessEntity, contact));
    em.flush();
    for (String alias : Optional.ofNullable(in.payerAliases()).orElse(List.of())) {
      addAlias(c.id, alias);
    }
    Customer created = load(in.accountNumber(), false);
    outbox.publish(
        "Customer", created.accountNumber(), "CustomerCreated", created.onboardedOn(), created);
    return created;
  }

  private BusinessEntityEntity newBusinessEntity() {
    BusinessEntityEntity e = new BusinessEntityEntity();
    em.persist(e);
    return e;
  }

  private void addAddress(BusinessEntityEntity store, Address a) {
    AddressEntity address =
        new AddressEntity(
            a.addressCode(),
            a.addressName(),
            a.postalCode(),
            refs.stateProvince(a.countryRegionCode(), a.stateProvinceCode()),
            a.city(),
            a.addressLine1(),
            a.addressLine2());
    em.persist(address);
    for (AddressTypeEntity type : contactPoints.findAddressTypes(a.addressTypes())) {
      em.persist(new BusinessEntityAddressEntity(store, address, type));
    }
  }

  private void addContact(BusinessEntityEntity store, Contact c) {
    ContactTypeEntity type = refs.contactType(c.contactType());
    PersonEntity person = new PersonEntity(newBusinessEntity(), c.lastName(), c.firstName());
    em.persist(person);
    if (c.emailAddress() != null) em.persist(new EmailAddressEntity(person, c.emailAddress()));
    if (c.phoneNumber() != null) {
      em.persist(
          new PersonPhoneEntity(
              person, c.phoneNumber(), contactPoints.findPhoneNumberType("Work")));
    }
    em.persist(new BusinessEntityContactEntity(store, person, type));
  }

  public void addAlias(long customerId, String alias) {
    jdbc.sql(
            """
            INSERT INTO ar.customer_payer_alias (customer_id, payer_name) VALUES (:id, :alias)
            ON CONFLICT DO NOTHING
            """)
        .param("id", customerId)
        .param("alias", PayerNames.normalize(alias))
        .update();
  }

  private static void assertMayChange(CustomerPatch patch, CurrentPrincipal p) {
    boolean creditChange = patch.creditLimitJpy() != null || patch.creditStatus() != null;
    boolean salesChange =
        patch.name() != null
            || patch.territoryCode() != null
            || patch.salesPersonNumber() != null
            || patch.priceListCode() != null
            || patch.paymentTermCode() != null
            || patch.isActive() != null;
    if (creditChange && !p.hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
      throw ApiException.forbidden(
          "Only credit.controller may change creditLimitJpy or creditStatus");
    }
    if (salesChange && !p.hasAnyRole(Roles.SALES_MANAGER, Roles.ADMIN)) {
      throw ApiException.forbidden("Only sales.manager may change commercial attributes");
    }
  }

  public Customer patch(String code, int expectedVersion, CustomerPatch patch) {
    assertMayChange(patch, CurrentPrincipal.get());
    return tx.run(() -> {
      Customer before = load(code, true);
      ETags.check(expectedVersion, before.audit().rowVersion(), "Customer");
      if (patch.paymentTermCode() != null) refs.paymentTerm(patch.paymentTermCode());
      int updated =
          customers.patch(
              code,
              expectedVersion,
              patch.territoryCode() == null ? null : refs.territory(patch.territoryCode()).getId(),
              patch.priceListCode() == null ? null : refs.priceList(patch.priceListCode()).getId(),
              patch.paymentTermCode(),
              Money.parse("creditLimitJpy", patch.creditLimitJpy()),
              patch.creditStatus(),
              patch.isActive());
      if (updated == 0) throw ApiException.preconditionFailed("Customer was modified concurrently");
      if (patch.name() != null || patch.salesPersonNumber() != null) {
        SalesPersonEntity salesPerson = refs.salesPersonOrNull(patch.salesPersonNumber());
        customers.patchStore(code, patch.name(), salesPerson == null ? null : salesPerson.getId());
      }
      Customer after = load(code, false);
      Map<String, Object> changes = new LinkedHashMap<>();
      diff(changes, "name", before.name(), after.name());
      diff(changes, "territoryCode", before.territoryCode(), after.territoryCode());
      diff(changes, "salesPersonNumber", before.salesPersonNumber(), after.salesPersonNumber());
      diff(changes, "priceListCode", before.priceListCode(), after.priceListCode());
      diff(changes, "paymentTermCode", before.paymentTermCode(), after.paymentTermCode());
      diff(changes, "creditLimitJpy", before.creditLimitJpy(), after.creditLimitJpy());
      diff(changes, "creditStatus", before.creditStatus(), after.creditStatus());
      diff(changes, "isActive", before.isActive(), after.isActive());
      outbox.publish(
          "Customer",
          code,
          "CustomerUpdated",
          BusinessCalendar.today(),
          Outbox.payload(
              "accountNumber", code, "changes", changes, "rowVersion", after.audit().rowVersion()));
      return after;
    });
  }

  private static void diff(Map<String, Object> out, String field, Object before, Object after) {
    if (!Objects.equals(before, after))
      out.put(field, Map.of("from", String.valueOf(before), "to", String.valueOf(after)));
  }
}
