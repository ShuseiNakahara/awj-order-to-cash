package com.awj.o2c.masterdata;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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

    public record Site(@NotBlank String siteCode,
                       @NotBlank @Pattern(regexp = "BILL_TO|SHIP_TO|BOTH") String siteUsage,
                       @NotBlank String name, String postalCode,
                       @NotBlank String countryCode, @NotBlank String regionCode,
                       @NotBlank String city, @NotBlank String addressLine1, String addressLine2,
                       String phone, String contactName, String contactEmail) {}

    public record CustomerInput(@NotBlank String customerCode, @NotBlank String name, String nameKana,
                                @Pattern(regexp = "[0-9]{13}") String corporateNumber,
                                @NotBlank @Pattern(regexp = "MASS_RETAILER|SPECIALTY_DEALER|ECOMMERCE|CORPORATE|OVERSEAS_DISTRIBUTOR") String customerSegment,
                                String parentCustomerCode, @NotBlank String territoryCode, String accountManagerCode,
                                @NotBlank String priceListCode, @NotBlank String paymentTermCode,
                                @NotBlank @Pattern(regexp = "[A-Z]{3}") String currencyCode,
                                @Pattern(regexp = "DOMESTIC|EXPORT") String taxTreatment,
                                String creditLimitJpy,
                                @Pattern(regexp = "EDI|EMAIL|POST|PORTAL") String invoiceDeliveryMethod,
                                LocalDate onboardedOn, List<String> payerAliases,
                                @NotEmpty List<@Valid Site> sites) {}

    public record CustomerPatch(String name, String territoryCode, String accountManagerCode, String priceListCode,
                                String paymentTermCode, String creditLimitJpy,
                                @Pattern(regexp = "ACTIVE|ON_HOLD|BLOCKED") String creditStatus, Boolean isActive) {}

    public record Customer(String customerCode, String name, String nameKana, String corporateNumber,
                           String customerSegment, String parentCustomerCode, String territoryCode,
                           String accountManagerCode, String priceListCode, String paymentTermCode, String currencyCode,
                           String taxTreatment, String creditLimitJpy, String creditStatus, String invoiceDeliveryMethod,
                           LocalDate onboardedOn, boolean isActive, List<String> payerAliases, List<Site> sites,
                           @JsonUnwrapped Audit audit) {}

    private record Row(long id, long territoryId, Customer customer) {}

    private static final String SELECT = """
        SELECT c.customer_id, c.customer_code, c.name, c.name_kana, c.corporate_number, c.customer_segment,
               p.customer_code AS parent_code, t.territory_code, c.sales_territory_id, e.employee_code,
               pl.price_list_code, c.payment_term_code, c.currency_code, c.tax_treatment, c.credit_limit_jpy,
               c.credit_status, c.invoice_delivery_method, c.onboarded_on, c.is_active,
               c.created_at, c.created_by, c.updated_at, c.updated_by, c.row_version
        FROM mdm.customer c
        JOIN mdm.sales_territory t ON t.sales_territory_id = c.sales_territory_id
        JOIN mdm.price_list pl ON pl.price_list_id = c.price_list_id
        LEFT JOIN mdm.customer p ON p.customer_id = c.parent_customer_id
        LEFT JOIN mdm.employee e ON e.employee_id = c.account_manager_id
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
        return new Row(rs.getLong("customer_id"), rs.getLong("sales_territory_id"), new Customer(
            rs.getString("customer_code"), rs.getString("name"), rs.getString("name_kana"),
            rs.getString("corporate_number"), rs.getString("customer_segment"), rs.getString("parent_code"),
            rs.getString("territory_code"), rs.getString("employee_code"), rs.getString("price_list_code"),
            rs.getString("payment_term_code"), rs.getString("currency_code"), rs.getString("tax_treatment"),
            Money.str(rs.getBigDecimal("credit_limit_jpy")), rs.getString("credit_status"),
            rs.getString("invoice_delivery_method"), rs.getObject("onboarded_on", LocalDate.class),
            rs.getBoolean("is_active"), List.of(), List.of(), Audit.from(rs)));
    }

    private List<Customer> withChildren(List<Row> rows) {
        if (rows.isEmpty()) return List.of();
        Long[] ids = rows.stream().map(Row::id).toArray(Long[]::new);
        Map<Long, List<Site>> sites = new HashMap<>();
        jdbc.sql("""
                SELECT customer_id, site_code, site_usage, name, postal_code, country_code, region_code, city,
                       address_line1, address_line2, phone, contact_name, contact_email
                FROM mdm.customer_site WHERE customer_id = ANY(:ids) AND is_active ORDER BY customer_id, site_code
                """).param("ids", ids)
            .query(rs -> {
                sites.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Site(rs.getString(2), rs.getString(3),
                    rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                    rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13)));
            });
        Map<Long, List<String>> aliases = new HashMap<>();
        jdbc.sql("SELECT customer_id, payer_name FROM mdm.customer_payer_alias WHERE customer_id = ANY(:ids) ORDER BY 1, 2")
            .param("ids", ids)
            .query(rs -> { aliases.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getString(2)); });
        return rows.stream().map(r -> {
            Customer c = r.customer();
            return new Customer(c.customerCode(), c.name(), c.nameKana(), c.corporateNumber(), c.customerSegment(),
                c.parentCustomerCode(), c.territoryCode(), c.accountManagerCode(), c.priceListCode(), c.paymentTermCode(),
                c.currencyCode(), c.taxTreatment(), c.creditLimitJpy(), c.creditStatus(), c.invoiceDeliveryMethod(),
                c.onboardedOn(), c.isActive(), aliases.getOrDefault(r.id(), List.of()),
                sites.getOrDefault(r.id(), List.of()), c.audit());
        }).toList();
    }

    public Page<Customer> list(OffsetDateTime since, String cursor, Integer limitParam, String territoryCode) {
        int limit = Cursor.limit(limitParam);
        Cursor c = Cursor.decode(cursor);
        return tx.read(() -> {
            List<Long> visible = scope.territories();
            List<Row> rows = jdbc.sql(SELECT + """
                    WHERE (CAST(:since AS timestamptz) IS NULL OR c.updated_at >= CAST(:since AS timestamptz))
                      AND (CAST(:cAt AS timestamptz) IS NULL OR (c.updated_at, c.customer_code) > (CAST(:cAt AS timestamptz), CAST(:cKey AS text)))
                      AND (CAST(:terr AS text) IS NULL OR t.territory_code = CAST(:terr AS text))
                      AND """ + DataScope.predicate("c.sales_territory_id", visible) + """
                    ORDER BY c.updated_at, c.customer_code LIMIT :lim
                    """)
                .param("since", since).param("cAt", c == null ? null : c.updatedAt()).param("cKey", c == null ? null : c.key())
                .param("terr", territoryCode).param("scopeTerritories", DataScope.array(visible)).param("lim", limit + 1)
                .query((rs, i) -> row(rs)).list();
            List<Customer> items = withChildren(rows);
            return Page.of(items, limit, x -> x.audit().updatedAt(), Customer::customerCode);
        });
    }

    public Customer get(String code) {
        return tx.read(() -> load(code, true));
    }

    Customer load(String code, boolean checkScope) {
        Row r = jdbc.sql(SELECT + " WHERE c.customer_code = :code").param("code", code)
            .query((rs, i) -> row(rs)).optional()
            .orElseThrow(() -> ApiException.notFound("Customer", code));
        if (checkScope) scope.assertVisible(r.territoryId(), "Customer", code);
        return withChildren(List.of(r)).getFirst();
    }

    public Customer create(CustomerInput in) {
        CurrentPrincipal p = CurrentPrincipal.get();
        BigDecimal creditLimit = Money.parse("creditLimitJpy", in.creditLimitJpy());
        if (creditLimit != null && creditLimit.signum() != 0 && !p.hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
            throw ApiException.forbidden("Only credit.controller may set creditLimitJpy");
        }
        long territory = refs.territory(in.territoryCode());
        Long manager = refs.employeeOrNull(in.accountManagerCode());
        long priceList = refs.priceList(in.priceListCode());
        refs.paymentTerm(in.paymentTermCode());
        refs.currency(in.currencyCode());
        Long parent = in.parentCustomerCode() == null ? null : refs.customer(in.parentCustomerCode());
        long id = jdbc.sql("""
                INSERT INTO mdm.customer (customer_code, name, name_kana, corporate_number, customer_segment,
                    parent_customer_id, sales_territory_id, account_manager_id, price_list_id, payment_term_code,
                    currency_code, tax_treatment, credit_limit_jpy, invoice_delivery_method, onboarded_on)
                VALUES (:code, :name, :kana, :corp, :seg, :parent, :terr, :mgr, :pl, :term, :cur, :tax, :limit, :deliv, :onb)
                RETURNING customer_id
                """)
            .param("code", in.customerCode()).param("name", in.name()).param("kana", in.nameKana())
            .param("corp", in.corporateNumber()).param("seg", in.customerSegment()).param("parent", parent)
            .param("terr", territory).param("mgr", manager).param("pl", priceList).param("term", in.paymentTermCode())
            .param("cur", in.currencyCode()).param("tax", in.taxTreatment() == null ? "DOMESTIC" : in.taxTreatment())
            .param("limit", creditLimit == null ? BigDecimal.ZERO : creditLimit)
            .param("deliv", in.invoiceDeliveryMethod() == null ? "EMAIL" : in.invoiceDeliveryMethod())
            .param("onb", in.onboardedOn() == null ? BusinessCalendar.today() : in.onboardedOn())
            .query(Long.class).single();
        for (Site s : in.sites()) {
            jdbc.sql("""
                    INSERT INTO mdm.customer_site (customer_id, site_code, site_usage, name, postal_code, country_code,
                        region_code, city, address_line1, address_line2, phone, contact_name, contact_email)
                    VALUES (:id, :code, :usage, :name, :zip, :country, :region, :city, :a1, :a2, :phone, :cname, :cmail)
                    """)
                .param("id", id).param("code", s.siteCode()).param("usage", s.siteUsage()).param("name", s.name())
                .param("zip", s.postalCode()).param("country", s.countryCode()).param("region", s.regionCode())
                .param("city", s.city()).param("a1", s.addressLine1()).param("a2", s.addressLine2())
                .param("phone", s.phone()).param("cname", s.contactName()).param("cmail", s.contactEmail())
                .update();
        }
        if (in.sites().stream().noneMatch(s -> !s.siteUsage().equals("SHIP_TO"))
            || in.sites().stream().noneMatch(s -> !s.siteUsage().equals("BILL_TO"))) {
            throw ApiException.unprocessable("sites", "A customer needs at least one bill-to and one ship-to site");
        }
        for (String alias : Optional.ofNullable(in.payerAliases()).orElse(List.of())) {
            addAlias(id, alias);
        }
        Customer created = load(in.customerCode(), false);
        outbox.publish("Customer", created.customerCode(), "CustomerCreated", created.onboardedOn(), created);
        return created;
    }

    void addAlias(long customerId, String alias) {
        jdbc.sql("""
                INSERT INTO mdm.customer_payer_alias (customer_id, payer_name) VALUES (:id, :alias)
                ON CONFLICT DO NOTHING
                """).param("id", customerId).param("alias", PayerNames.normalize(alias)).update();
    }

    public Customer patch(String code, int expectedVersion, CustomerPatch patch) {
        CurrentPrincipal p = CurrentPrincipal.get();
        boolean creditChange = patch.creditLimitJpy() != null || patch.creditStatus() != null;
        boolean salesChange = patch.name() != null || patch.territoryCode() != null || patch.accountManagerCode() != null
            || patch.priceListCode() != null || patch.paymentTermCode() != null || patch.isActive() != null;
        if (creditChange && !p.hasAnyRole(Roles.CREDIT, Roles.ADMIN)) {
            throw ApiException.forbidden("Only credit.controller may change creditLimitJpy or creditStatus");
        }
        if (salesChange && !p.hasAnyRole(Roles.SALES_MANAGER, Roles.ADMIN)) {
            throw ApiException.forbidden("Only sales.manager may change commercial attributes");
        }
        return tx.run(() -> {
            Customer before = load(code, true);
            ETags.check(expectedVersion, before.audit().rowVersion(), "Customer");
            if (patch.paymentTermCode() != null) refs.paymentTerm(patch.paymentTermCode());
            jdbc.sql("""
                    UPDATE mdm.customer SET
                        name = COALESCE(:name, name),
                        sales_territory_id = COALESCE(:terr, sales_territory_id),
                        account_manager_id = COALESCE(:mgr, account_manager_id),
                        price_list_id = COALESCE(:pl, price_list_id),
                        payment_term_code = COALESCE(:term, payment_term_code),
                        credit_limit_jpy = COALESCE(:limit, credit_limit_jpy),
                        credit_status = COALESCE(:cs, credit_status),
                        is_active = COALESCE(:active, is_active)
                    WHERE customer_code = :code AND row_version = :v
                    """)
                .param("name", patch.name())
                .param("terr", patch.territoryCode() == null ? null : refs.territory(patch.territoryCode()))
                .param("mgr", refs.employeeOrNull(patch.accountManagerCode()))
                .param("pl", patch.priceListCode() == null ? null : refs.priceList(patch.priceListCode()))
                .param("term", patch.paymentTermCode())
                .param("limit", Money.parse("creditLimitJpy", patch.creditLimitJpy()))
                .param("cs", patch.creditStatus()).param("active", patch.isActive())
                .param("code", code).param("v", expectedVersion)
                .update();
            Customer after = load(code, false);
            Map<String, Object> changes = new LinkedHashMap<>();
            diff(changes, "name", before.name(), after.name());
            diff(changes, "territoryCode", before.territoryCode(), after.territoryCode());
            diff(changes, "accountManagerCode", before.accountManagerCode(), after.accountManagerCode());
            diff(changes, "priceListCode", before.priceListCode(), after.priceListCode());
            diff(changes, "paymentTermCode", before.paymentTermCode(), after.paymentTermCode());
            diff(changes, "creditLimitJpy", before.creditLimitJpy(), after.creditLimitJpy());
            diff(changes, "creditStatus", before.creditStatus(), after.creditStatus());
            diff(changes, "isActive", before.isActive(), after.isActive());
            outbox.publish("Customer", code, "CustomerUpdated", BusinessCalendar.today(),
                Outbox.payload("customerCode", code, "changes", changes, "rowVersion", after.audit().rowVersion()));
            return after;
        });
    }

    private static void diff(Map<String, Object> out, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) out.put(field, Map.of("from", String.valueOf(before), "to", String.valueOf(after)));
    }
}
