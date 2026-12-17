package com.awj.o2c.masterdata;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Small read-mostly reference resources: territories, employees, warehouses, exchange rates. */
@RestController
public class ReferenceController {

    public record SalesTerritory(String territoryCode, String name, String territoryGroup, String parentTerritoryCode,
                                 boolean isActive) {}

    public record Employee(String employeeCode, String familyName, String givenName, String department, String jobTitle,
                           String managerEmployeeCode, String territoryCode, LocalDate hireDate, LocalDate terminationDate,
                           @JsonUnwrapped Audit audit) {}

    public record Warehouse(String warehouseCode, String name, String countryCode, String regionCode) {}

    public record ExchangeRate(@NotBlank String currencyCode, @NotNull LocalDate rateDate, @NotBlank String rateToJpy) {}

    public record ExchangeRates(@NotEmpty List<@Valid ExchangeRate> items) {}

    private final JdbcClient jdbc;
    private final Tx tx;

    public ReferenceController(JdbcClient jdbc, Tx tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    @GetMapping("/sales-territories")
    @PreAuthorize("hasAuthority('SCOPE_masterdata.read')")
    public Map<String, Object> territories() {
        return Map.of("items", jdbc.sql("""
                SELECT t.territory_code, t.name, t.territory_group, p.territory_code, t.is_active
                FROM mdm.sales_territory t LEFT JOIN mdm.sales_territory p ON p.sales_territory_id = t.parent_territory_id
                ORDER BY t.territory_code
                """)
            .query((rs, i) -> new SalesTerritory(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getBoolean(5)))
            .list());
    }

    @GetMapping("/employees")
    @PreAuthorize("hasAuthority('SCOPE_masterdata.read')")
    public Page<Employee> employees(@RequestParam(required = false) OffsetDateTime updatedSince,
                                    @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        int lim = Cursor.limit(limit);
        Cursor c = Cursor.decode(cursor);
        List<Employee> rows = jdbc.sql("""
                SELECT e.employee_code, e.family_name, e.given_name, e.department, e.job_title, m.employee_code AS mgr,
                       (SELECT t.territory_code FROM mdm.sales_territory_assignment a
                          JOIN mdm.sales_territory t USING (sales_territory_id)
                         WHERE a.employee_id = e.employee_id AND a.valid_from <= :today
                           AND (a.valid_to IS NULL OR a.valid_to > :today)
                         ORDER BY a.valid_from DESC LIMIT 1) AS territory_code,
                       e.hire_date, e.termination_date,
                       e.created_at, e.created_by, e.updated_at, e.updated_by, e.row_version
                FROM mdm.employee e LEFT JOIN mdm.employee m ON m.employee_id = e.manager_employee_id
                WHERE (CAST(:since AS timestamptz) IS NULL OR e.updated_at >= CAST(:since AS timestamptz))
                  AND (CAST(:cAt AS timestamptz) IS NULL OR (e.updated_at, e.employee_code) > (CAST(:cAt AS timestamptz), CAST(:cKey AS text)))
                ORDER BY e.updated_at, e.employee_code LIMIT :lim
                """)
            .param("today", BusinessCalendar.today()).param("since", updatedSince)
            .param("cAt", c == null ? null : c.updatedAt()).param("cKey", c == null ? null : c.key()).param("lim", lim + 1)
            .query((rs, i) -> new Employee(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getObject(8, LocalDate.class),
                rs.getObject(9, LocalDate.class), Audit.from(rs)))
            .list();
        return Page.of(rows, lim, e -> e.audit().updatedAt(), Employee::employeeCode);
    }

    @GetMapping("/warehouses")
    @PreAuthorize("hasAuthority('SCOPE_masterdata.read')")
    public Map<String, Object> warehouses() {
        return Map.of("items", jdbc.sql("""
                SELECT warehouse_code, name, country_code, region_code FROM mdm.warehouse WHERE is_active ORDER BY 1
                """)
            .query((rs, i) -> new Warehouse(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
            .list());
    }

    @GetMapping("/exchange-rates")
    @PreAuthorize("hasAuthority('SCOPE_masterdata.read')")
    public Map<String, Object> rates(@RequestParam(required = false) String currencyCode,
                                     @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        return Map.of("items", jdbc.sql("""
                SELECT currency_code, rate_date, rate_to_jpy FROM ref.exchange_rate
                WHERE (CAST(:cur AS text) IS NULL OR currency_code = CAST(:cur AS text))
                  AND rate_date >= COALESCE(CAST(:from AS date), CURRENT_DATE - 31)
                  AND rate_date <= COALESCE(CAST(:to AS date), CURRENT_DATE + 1)
                ORDER BY rate_date, currency_code LIMIT 5000
                """)
            .param("cur", currencyCode).param("from", from).param("to", to)
            .query((rs, i) -> new ExchangeRate(rs.getString(1).trim(), rs.getObject(2, LocalDate.class),
                Money.str(rs.getBigDecimal(3))))
            .list());
    }

    @PutMapping("/exchange-rates")
    @PreAuthorize("hasAuthority('SCOPE_masterdata.write') and hasAnyRole('finance.controller','o2c.admin')")
    public ResponseEntity<Void> upsertRates(@Valid @RequestBody ExchangeRates in) {
        tx.run(() -> {
            for (ExchangeRate r : in.items()) {
                if (r.currencyCode().equals("JPY")) throw ApiException.badRequest("JPY is the functional currency");
                jdbc.sql("""
                        INSERT INTO ref.exchange_rate (currency_code, rate_date, rate_to_jpy, source)
                        VALUES (:c, :d, :r, 'API')
                        ON CONFLICT (currency_code, rate_date) DO UPDATE SET rate_to_jpy = EXCLUDED.rate_to_jpy
                        WHERE ref.exchange_rate.rate_to_jpy IS DISTINCT FROM EXCLUDED.rate_to_jpy
                        """)
                    .param("c", r.currencyCode()).param("d", r.rateDate())
                    .param("r", Money.required("rateToJpy", r.rateToJpy())).update();
            }
            return null;
        });
        return ResponseEntity.noContent().build();
    }
}
