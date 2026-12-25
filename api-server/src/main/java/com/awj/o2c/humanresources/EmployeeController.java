package com.awj.o2c.humanresources;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class EmployeeController {

  public record Employee(
      String employeeNumber,
      String lastName,
      String firstName,
      String emailAddress,
      String departmentName,
      String jobTitle,
      String managerEmployeeNumber,
      String territoryCode,
      LocalDate hireDate,
      boolean currentFlag,
      @JsonUnwrapped Audit audit) {}

  private final JdbcClient jdbc;

  public EmployeeController(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping("/employees")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Page<Employee> list(
      @RequestParam(required = false) OffsetDateTime updatedSince,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    int lim = Cursor.limit(limit);
    Cursor c = Cursor.decode(cursor);
    List<Employee> rows =
        jdbc.sql(
                """
                SELECT e.employee_number, p.last_name, p.first_name,
                       (SELECT min(m.email_address) FROM person.email_address m
                         WHERE m.business_entity_id = e.business_entity_id) AS email_address,
                       (SELECT d.name FROM human_resources.employee_department_history h
                          JOIN human_resources.department d ON d.department_id = h.department_id
                         WHERE h.business_entity_id = e.business_entity_id AND h.start_date <= :today
                           AND (h.end_date IS NULL OR h.end_date >= :today)
                         ORDER BY h.start_date DESC LIMIT 1) AS department_name,
                       e.job_title, m.employee_number AS manager, t.territory_code, e.hire_date, e.current_flag,
                       e.created_at, e.created_by, e.updated_at, e.updated_by, e.row_version
                FROM human_resources.employee e
                JOIN person.person p ON p.business_entity_id = e.business_entity_id
                LEFT JOIN human_resources.employee m ON m.business_entity_id = e.manager_id
                LEFT JOIN sales.sales_person sp ON sp.business_entity_id = e.business_entity_id
                LEFT JOIN sales.sales_territory t ON t.territory_id = sp.territory_id
                WHERE\
                """
                    + Cursor.where("e", "employee_number")
                    + """
                    ORDER BY e.updated_at, e.employee_number LIMIT :lim
                    """)
            .param("today", BusinessCalendar.today())
            .params(Cursor.params(updatedSince, c))
            .param("lim", lim + 1)
            .query((rs, i) ->
                new Employee(
                    rs.getString(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getString(4),
                    rs.getString(5),
                    rs.getString(6),
                    rs.getString(7),
                    rs.getString(8),
                    rs.getObject(9, LocalDate.class),
                    rs.getBoolean(10),
                    Audit.from(rs)))
            .list();
    return Page.of(rows, lim, e -> e.audit().updatedAt(), Employee::employeeNumber);
  }
}
