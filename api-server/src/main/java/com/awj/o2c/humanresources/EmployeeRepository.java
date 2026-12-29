package com.awj.o2c.humanresources;

import com.awj.o2c.common.PagedRepository;
import java.util.Optional;

public interface EmployeeRepository extends PagedRepository<Employee, Long> {
  Optional<Employee> findByEmployeeNumber(String employeeNumber);
}
