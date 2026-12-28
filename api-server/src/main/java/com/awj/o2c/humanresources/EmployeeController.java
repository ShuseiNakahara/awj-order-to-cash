package com.awj.o2c.humanresources;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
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

  private final EntityManager em;

  public EmployeeController(EntityManager em) {
    this.em = em;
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
        em.createQuery(
                """
                select e.employeeNumber, p.lastName, p.firstName,
                       (select min(m.emailAddress) from EmailAddressEntity m where m.person.id = e.id),
                       (select h.department.name from EmployeeDepartmentHistoryEntity h
                        where h.employee.id = e.id and h.startDate <= :today
                          and (h.endDate is null or h.endDate >= :today)
                        order by h.startDate desc limit 1),
                       e.jobTitle, m.employeeNumber, t.territoryCode, e.hireDate, e.currentFlag, e.audit
                from EmployeeEntity e join e.person p left join e.manager m
                left join SalesPersonEntity s on s.id = e.id left join s.territory t
                where e.audit.updatedAt >= :since
                  and (e.audit.updatedAt, e.employeeNumber) > (:afterAt, :afterKey)
                order by e.audit.updatedAt, e.employeeNumber
                """,
                Employee.class)
            .setParameter("today", BusinessCalendar.today())
            .setParameter("since", Cursor.since(updatedSince))
            .setParameter("afterAt", c.updatedAt())
            .setParameter("afterKey", c.key())
            .setMaxResults(lim + 1)
            .getResultList();
    return Page.of(rows, lim, e -> e.audit().updatedAt(), Employee::employeeNumber);
  }
}
