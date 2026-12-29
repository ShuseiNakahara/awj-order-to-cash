package com.awj.o2c.humanresources;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.sales.SalesPerson;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;

public record EmployeeResponse(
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
    @JsonUnwrapped Audit audit) {

  static EmployeeResponse of(Employee e) {
    return new EmployeeResponse(
        e.getEmployeeNumber(),
        e.getLastName(),
        e.getFirstName(),
        e.getEmailAddress(),
        e.departmentOn(BusinessCalendar.today()).map(Department::getName).orElse(null),
        e.getJobTitle(),
        e.getManager() == null ? null : e.getManager().getEmployeeNumber(),
        e instanceof SalesPerson s && s.getTerritory() != null
            ? s.getTerritory().getTerritoryCode()
            : null,
        e.getHireDate(),
        e.isCurrent(),
        Audit.of(e));
  }
}
