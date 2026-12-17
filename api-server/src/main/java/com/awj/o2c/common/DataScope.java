package com.awj.o2c.common;

import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Row-level data scope. Principals whose only sales role is {@code sales.rep}
 * see customers (and their documents) in the territories assigned to their
 * employee record today, including child territories. Everybody else with a
 * valid scope sees all rows. A sales rep with no linked employee sees nothing.
 */
@Component
public class DataScope {
    private final JdbcClient jdbc;

    public DataScope(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return null for unrestricted, otherwise the visible territory ids (possibly empty). */
    public List<Long> territories() {
        CurrentPrincipal p = CurrentPrincipal.get();
        boolean restricted = p.hasRole(Roles.SALES_REP)
            && !p.hasAnyRole(Roles.SALES_MANAGER, Roles.ADMIN, Roles.AUDITOR, Roles.CREDIT,
                             Roles.BILLING, Roles.AR, Roles.FINANCE, Roles.WAREHOUSE);
        if (!restricted) return null;
        return jdbc.sql("""
                WITH RECURSIVE t AS (
                    SELECT a.sales_territory_id
                    FROM mdm.employee e
                    JOIN mdm.sales_territory_assignment a ON a.employee_id = e.employee_id
                    WHERE e.idp_subject = :sub
                      AND a.valid_from <= :today AND (a.valid_to IS NULL OR a.valid_to > :today)
                    UNION
                    SELECT c.sales_territory_id FROM mdm.sales_territory c JOIN t ON c.parent_territory_id = t.sales_territory_id
                )
                SELECT sales_territory_id FROM t
                """)
            .param("sub", p.subject())
            .param("today", BusinessCalendar.today())
            .query(Long.class).list();
    }

    /** SQL predicate on a territory id column; binds :scopeTerritories. */
    public static String predicate(String column, List<Long> scope) {
        // padded: Java text blocks strip trailing blanks of the SQL around it
        if (scope == null) return " TRUE\n";
        if (scope.isEmpty()) return " FALSE\n";
        return " " + column + " = ANY(:scopeTerritories)\n";
    }

    public static Long[] array(List<Long> scope) {
        return scope == null ? new Long[0] : scope.toArray(Long[]::new);
    }

    public void assertVisible(long territoryId, String what, String key) {
        List<Long> scope = territories();
        if (scope != null && !scope.contains(territoryId)) {
            // Same answer as for a missing row: do not reveal existence.
            throw ApiException.notFound(what, key);
        }
    }
}
