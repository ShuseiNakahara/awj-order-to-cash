package com.awj.o2c.humanresources;

import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import java.time.OffsetDateTime;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EmployeeController {
  private final EmployeeService service;

  public EmployeeController(EmployeeService service) {
    this.service = service;
  }

  @GetMapping("/employees")
  @PreAuthorize("hasAuthority('SCOPE_organization.read')")
  public Page<EmployeeResponse> list(
      @RequestParam(required = false) OffsetDateTime updatedSince,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.list(new PageRequest(updatedSince, cursor, limit));
  }
}
