package com.awj.o2c.humanresources;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.ResourceType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class EmployeeService {
  private static final Filter<Employee> FILTER = new Filter<Employee>().updateTime();

  private final EmployeeRepository employees;

  public EmployeeService(EmployeeRepository employees) {
    this.employees = employees;
  }

  public EmployeeResponse get(String employeeNumber) {
    return employees
        .findByEmployeeNumber(employeeNumber)
        .map(EmployeeResponse::of)
        .orElseThrow(() -> ApiException.notFound("Employee", employeeNumber));
  }

  public Page<EmployeeResponse> list(PageRequest page) {
    return employees.findPage(
        ResourceType.EMPLOYEE,
        FILTER.parse(page.filter()),
        page,
        "employeeNumber",
        Employee::getEmployeeNumber,
        EmployeeResponse::of);
  }
}
