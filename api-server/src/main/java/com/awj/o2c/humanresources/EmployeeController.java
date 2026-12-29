package com.awj.o2c.humanresources;

import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EmployeeController {
  private final EmployeeService service;

  public EmployeeController(EmployeeService service) {
    this.service = service;
  }

  @GetMapping("/employees")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Page<EmployeeResponse> list(PageRequest page) {
    return service.list(page);
  }

  @GetMapping("/employees/{employee}")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public EmployeeResponse get(@PathVariable String employee) {
    return service.get(employee);
  }
}
