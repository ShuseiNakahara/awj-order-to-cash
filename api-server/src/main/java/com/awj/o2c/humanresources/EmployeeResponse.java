package com.awj.o2c.humanresources;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.sales.SalesPerson;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;

public record EmployeeResponse(
    String name,
    String familyName,
    String givenName,
    String emailAddress,
    String department,
    String jobTitle,
    String managerEmployee,
    String salesTerritory,
    LocalDate hireDate,
    boolean active,
    @JsonUnwrapped Audit audit) {

  static EmployeeResponse of(Employee e) {
    return new EmployeeResponse(
        ResourceType.EMPLOYEE.nameOf(e.getEmployeeNumber()),
        e.getLastName(),
        e.getFirstName(),
        e.getEmailAddress(),
        e.departmentOn(BusinessCalendar.today()).map(Department::getName).orElse(null),
        e.getJobTitle(),
        e.getManager() == null
            ? null
            : ResourceType.EMPLOYEE.nameOf(e.getManager().getEmployeeNumber()),
        e instanceof SalesPerson s && s.getTerritory() != null
            ? ResourceType.SALES_TERRITORY.nameOf(s.getTerritory().getTerritoryCode())
            : null,
        e.getHireDate(),
        e.isCurrent(),
        Audit.of(e));
  }
}
