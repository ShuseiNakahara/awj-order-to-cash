package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class CustomerService {

  /**
   * An address used for several purposes carries several types. addressCode is unique across all
   * customers.
   */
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

  private record Row(long id, long storeId, long territoryId, Customer customer) {}

  private static final String SELECT =
      """
      SELECT c.customer_id, c.store_id, c.account_number, s.name, s.name_kana, s.corporate_number, s.customer_segment,
             p.account_number AS parent_code, t.territory_code, c.territory_id, e.employee_number,
             pl.price_list_code, c.payment_term_code, c.currency_code, c.tax_treatment, c.credit_limit_jpy,
             c.credit_status, c.invoice_delivery_method, c.onboarded_on, c.is_active,
             c.created_at, c.created_by, c.updated_at, c.updated_by, c.row_version
      FROM sales.customer c
      JOIN sales.store s ON s.business_entity_id = c.store_id
      JOIN sales.sales_territory t ON t.territory_id = c.territory_id
      JOIN sales.price_list pl ON pl.price_list_id = c.price_list_id
      LEFT JOIN sales.customer p ON p.customer_id = c.parent_customer_id
      LEFT JOIN human_resources.employee e ON e.business_entity_id = s.sales_person_id
      """;

  private final JdbcClient jdbc;
  private final Tx tx;
  private final Refs refs;
  private final DataScope scope;
  private final Outbox outbox;

  public CustomerService(JdbcClient jdbc, Tx tx, Refs refs, DataScope scope, Outbox outbox) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.refs = refs;
    this.scope = scope;
    this.outbox = outbox;
  }

  private static Row row(ResultSet rs) throws SQLException {
    return new Row(
        rs.getLong("customer_id"),
        rs.getLong("store_id"),
        rs.getLong("territory_id"),
        new Customer(
            rs.getString("account_number"),
            rs.getString("name"),
            rs.getString("name_kana"),
            rs.getString("corporate_number"),
            rs.getString("customer_segment"),
            rs.getString("parent_code"),
            rs.getString("territory_code"),
            rs.getString("employee_number"),
            rs.getString("price_list_code"),
            rs.getString("payment_term_code"),
            rs.getString("currency_code"),
            rs.getString("tax_treatment"),
            Money.str(rs.getBigDecimal("credit_limit_jpy")),
            rs.getString("credit_status"),
            rs.getString("invoice_delivery_method"),
            rs.getObject("onboarded_on", LocalDate.class),
            rs.getBoolean("is_active"),
            new ArrayList<>(),
            new ArrayList<>(),
            new ArrayList<>(),
            Audit.from(rs)));
  }

  private List<Customer> withChildren(List<Row> rows) {
    if (rows.isEmpty()) return List.of();
    Long[] ids = rows.stream().map(Row::id).toArray(Long[]::new);
    Map<Long, Customer> byId = new LinkedHashMap<>();
    rows.forEach(h -> byId.put(h.id(), h.customer()));
    Long[] storeIds = rows.stream().map(Row::storeId).toArray(Long[]::new);
    Map<Long, Customer> byStore = new HashMap<>();
    rows.forEach(h -> byStore.put(h.storeId(), h.customer()));
    jdbc.sql(
            """
            SELECT ba.business_entity_id, a.address_code, array_agg(t.name ORDER BY t.name), a.address_name, a.postal_code,
                   sp.country_region_code, sp.state_province_code, a.city, a.address_line1, a.address_line2
            FROM person.business_entity_address ba
            JOIN person.address_type t ON t.address_type_id = ba.address_type_id
            JOIN person.address a ON a.address_id = ba.address_id
            JOIN person.state_province sp ON sp.state_province_id = a.state_province_id
            WHERE ba.business_entity_id = ANY(:ids)
            GROUP BY ba.business_entity_id, a.address_id, sp.state_province_id ORDER BY 1, 2
            """)
        .param("ids", storeIds)
        .query(rs -> {
          byStore
              .get(rs.getLong(1))
              .addresses()
              .add(
                  new Address(
                      rs.getString(2),
                      List.of((String[]) rs.getArray(3).getArray()),
                      rs.getString(4),
                      rs.getString(5),
                      rs.getString(6),
                      rs.getString(7),
                      rs.getString(8),
                      rs.getString(9),
                      rs.getString(10)));
        });
    jdbc.sql(
            """
            SELECT bc.business_entity_id, ct.name, p.last_name, p.first_name,
                   (SELECT min(e.email_address) FROM person.email_address e WHERE e.business_entity_id = p.business_entity_id),
                   (SELECT min(f.phone_number) FROM person.person_phone f WHERE f.business_entity_id = p.business_entity_id)
            FROM person.business_entity_contact bc
            JOIN person.contact_type ct ON ct.contact_type_id = bc.contact_type_id
            JOIN person.person p ON p.business_entity_id = bc.person_id
            WHERE bc.business_entity_id = ANY(:ids) ORDER BY 1, bc.person_id, 2
            """)
        .param("ids", storeIds)
        .query(rs -> {
          byStore
              .get(rs.getLong(1))
              .contacts()
              .add(
                  new Contact(
                      rs.getString(2),
                      rs.getString(3),
                      rs.getString(4),
                      rs.getString(5),
                      rs.getString(6)));
        });
    jdbc.sql(
            "SELECT customer_id, payer_name FROM ar.customer_payer_alias WHERE customer_id = ANY(:ids) ORDER BY 1, 2")
        .param("ids", ids)
        .query(rs -> {
          byId.get(rs.getLong(1)).payerAliases().add(rs.getString(2));
        });
    return List.copyOf(byId.values());
  }

  public Page<Customer> list(
      OffsetDateTime since, String cursor, Integer limitParam, String territoryCode) {
    int limit = Cursor.limit(limitParam);
    Cursor c = Cursor.decode(cursor);
    return tx.read(() -> {
      List<Long> visible = scope.territories();
      List<Row> rows =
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
              .query((rs, i) -> row(rs))
              .list();
      List<Customer> items = withChildren(rows);
      return Page.of(items, limit, x -> x.audit().updatedAt(), Customer::accountNumber);
    });
  }

  public Customer get(String code) {
    return tx.read(() -> load(code, true));
  }

  Customer load(String code, boolean checkScope) {
    Row r =
        jdbc.sql(SELECT + " WHERE c.account_number = :code")
            .param("code", code)
            .query((rs, i) -> row(rs))
            .optional()
            .orElseThrow(() -> ApiException.notFound("Customer", code));
    if (checkScope) scope.assertVisible(r.territoryId(), "Customer", code);
    return withChildren(List.of(r)).getFirst();
  }

  public Customer create(CustomerInput in) {
    CurrentPrincipal p = CurrentPrincipal.get();
    BigDecimal creditLimit = Money.parse("creditLimitJpy", in.creditLimitJpy());
    if (creditLimit != null
        && creditLimit.signum() != 0
        && !p.hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
      throw ApiException.forbidden("Only credit.controller may set creditLimitJpy");
    }
    long territory = refs.territory(in.territoryCode());
    Long salesPerson = refs.salesPersonOrNull(in.salesPersonNumber());
    long priceList = refs.priceList(in.priceListCode());
    refs.paymentTerm(in.paymentTermCode());
    refs.currency(in.currencyCode());
    Long parent = in.parentAccountNumber() == null ? null : refs.customer(in.parentAccountNumber());
    if (!Set.of("Billing", "Shipping")
        .equals(
            in.addresses().stream()
                .flatMap(a -> a.addressTypes().stream())
                .collect(Collectors.toSet()))) {
      throw ApiException.unprocessable(
          "addresses", "A customer needs at least one Billing and one Shipping address");
    }
    long storeId = newBusinessEntity();
    jdbc.sql(
            """
            INSERT INTO sales.store (business_entity_id, name, name_kana, corporate_number, customer_segment, sales_person_id)
            VALUES (:id, :name, :kana, :corp, :seg, :sp)
            """)
        .param("id", storeId)
        .param("name", in.name())
        .param("kana", in.nameKana())
        .param("corp", in.corporateNumber())
        .param("seg", in.customerSegment())
        .param("sp", salesPerson)
        .update();
    long id =
        jdbc.sql(
                """
                INSERT INTO sales.customer (account_number, store_id, parent_customer_id, territory_id, price_list_id,
                    payment_term_code, currency_code, tax_treatment, credit_limit_jpy, invoice_delivery_method, onboarded_on)
                VALUES (:code, :store, :parent, :terr, :pl, :term, :cur, :tax, :limit, :deliv, :onb)
                RETURNING customer_id
                """)
            .param("code", in.accountNumber())
            .param("store", storeId)
            .param("parent", parent)
            .param("terr", territory)
            .param("pl", priceList)
            .param("term", in.paymentTermCode())
            .param("cur", in.currencyCode())
            .param("tax", in.taxTreatment() == null ? "DOMESTIC" : in.taxTreatment())
            .param("limit", creditLimit == null ? BigDecimal.ZERO : creditLimit)
            .param(
                "deliv", in.invoiceDeliveryMethod() == null ? "EMAIL" : in.invoiceDeliveryMethod())
            .param("onb", in.onboardedOn() == null ? BusinessCalendar.today() : in.onboardedOn())
            .query(Long.class)
            .single();
    in.addresses().forEach(a -> addAddress(storeId, a));
    Optional.ofNullable(in.contacts()).orElse(List.of()).forEach(c -> addContact(storeId, c));
    for (String alias : Optional.ofNullable(in.payerAliases()).orElse(List.of())) {
      addAlias(id, alias);
    }
    Customer created = load(in.accountNumber(), false);
    outbox.publish(
        "Customer", created.accountNumber(), "CustomerCreated", created.onboardedOn(), created);
    return created;
  }

  private long newBusinessEntity() {
    return jdbc.sql(
            "INSERT INTO person.business_entity DEFAULT VALUES RETURNING business_entity_id")
        .query(Long.class)
        .single();
  }

  private void addAddress(long storeId, Address a) {
    long id =
        jdbc.sql(
                """
                INSERT INTO person.address (address_code, address_name, postal_code, state_province_id, city, address_line1, address_line2)
                VALUES (:code, :name, :zip, :sp, :city, :a1, :a2) RETURNING address_id
                """)
            .param("code", a.addressCode())
            .param("name", a.addressName())
            .param("zip", a.postalCode())
            .param("sp", refs.stateProvince(a.countryRegionCode(), a.stateProvinceCode()))
            .param("city", a.city())
            .param("a1", a.addressLine1())
            .param("a2", a.addressLine2())
            .query(Long.class)
            .single();
    jdbc.sql(
            """
            INSERT INTO person.business_entity_address (business_entity_id, address_id, address_type_id)
            SELECT :s, :a, address_type_id FROM person.address_type WHERE name = ANY(:types)
            """)
        .param("s", storeId)
        .param("a", id)
        .param("types", a.addressTypes().toArray(String[]::new))
        .update();
  }

  private void addContact(long storeId, Contact c) {
    long type = refs.contactType(c.contactType());
    long id = newBusinessEntity();
    jdbc.sql(
            "INSERT INTO person.person (business_entity_id, person_type, last_name, first_name) VALUES (:id, 'SC', :l, :f)")
        .param("id", id)
        .param("l", c.lastName())
        .param("f", c.firstName())
        .update();
    if (c.emailAddress() != null) {
      jdbc.sql(
              "INSERT INTO person.email_address (business_entity_id, email_address) VALUES (:id, :m)")
          .param("id", id)
          .param("m", c.emailAddress())
          .update();
    }
    if (c.phoneNumber() != null) {
      jdbc.sql(
              """
              INSERT INTO person.person_phone (business_entity_id, phone_number, phone_number_type_id)
              SELECT :id, :p, phone_number_type_id FROM person.phone_number_type WHERE name = 'Work'
              """)
          .param("id", id)
          .param("p", c.phoneNumber())
          .update();
    }
    jdbc.sql(
            "INSERT INTO person.business_entity_contact (business_entity_id, person_id, contact_type_id) VALUES (:s, :id, :t)")
        .param("s", storeId)
        .param("id", id)
        .param("t", type)
        .update();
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
      // sales.customer carries the resource's version: update it even when only store attributes
      // change
      int updated =
          jdbc.sql(
                  """
                  UPDATE sales.customer SET
                      territory_id = COALESCE(:terr, territory_id),
                      price_list_id = COALESCE(:pl, price_list_id),
                      payment_term_code = COALESCE(:term, payment_term_code),
                      credit_limit_jpy = COALESCE(:limit, credit_limit_jpy),
                      credit_status = COALESCE(:cs, credit_status),
                      is_active = COALESCE(:active, is_active)
                  WHERE account_number = :code AND row_version = :v
                  """)
              .param(
                  "terr",
                  patch.territoryCode() == null ? null : refs.territory(patch.territoryCode()))
              .param(
                  "pl",
                  patch.priceListCode() == null ? null : refs.priceList(patch.priceListCode()))
              .param("term", patch.paymentTermCode())
              .param("limit", Money.parse("creditLimitJpy", patch.creditLimitJpy()))
              .param("cs", patch.creditStatus())
              .param("active", patch.isActive())
              .param("code", code)
              .param("v", expectedVersion)
              .update();
      if (updated == 0) throw ApiException.preconditionFailed("Customer was modified concurrently");
      if (patch.name() != null || patch.salesPersonNumber() != null) {
        jdbc.sql(
                """
                UPDATE sales.store SET name = COALESCE(:name, name), sales_person_id = COALESCE(:sp, sales_person_id)
                WHERE business_entity_id = (SELECT store_id FROM sales.customer WHERE account_number = :code)
                """)
            .param("name", patch.name())
            .param("sp", refs.salesPersonOrNull(patch.salesPersonNumber()))
            .param("code", code)
            .update();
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
