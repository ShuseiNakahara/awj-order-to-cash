package com.awj.o2c.humanresources;

import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class EmployeeService {
  private final EmployeeRepository employees;

  public EmployeeService(EmployeeRepository employees) {
    this.employees = employees;
  }

  public Page<EmployeeResponse> list(PageRequest page) {
    return employees.findPage(
        Specification.unrestricted(),
        page,
        "employeeNumber",
        Employee::getEmployeeNumber,
        EmployeeResponse::of);
  }
}
