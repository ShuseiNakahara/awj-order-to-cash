package com.awj.o2c.common;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Row-level data scope. Principals whose only sales role is {@code sales.rep} see customers (and
 * their documents) in the current territory of the sales person whose login_id is the token
 * subject. Everybody else with a valid scope sees all rows. A sales rep with no linked employee
 * sees nothing.
 */
@Component
public class DataScope {
  private final JdbcClient jdbc;

  public DataScope(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Returns null for unrestricted, otherwise the visible territory ids (possibly empty). */
  public List<Long> territories() {
    CurrentPrincipal p = CurrentPrincipal.get();
    boolean restricted =
        p.hasRole(Roles.SALES_REP)
            && !p.hasAnyRole(
                Roles.SALES_MANAGER,
                Roles.ADMIN,
                Roles.AUDITOR,
                Roles.CREDIT,
                Roles.BILLING,
                Roles.AR,
                Roles.FINANCE,
                Roles.WAREHOUSE);
    if (!restricted) return null;
    return jdbc.sql(
            """
            SELECT sp.territory_id FROM sales.sales_person sp
            JOIN human_resources.employee e ON e.business_entity_id = sp.business_entity_id
            WHERE e.login_id = :sub AND e.current_flag AND sp.territory_id IS NOT NULL
            """)
        .param("sub", p.subject())
        .query(Long.class)
        .list();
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
