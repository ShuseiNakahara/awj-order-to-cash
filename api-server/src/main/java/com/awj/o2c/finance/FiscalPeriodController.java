package com.awj.o2c.finance;

import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/fiscalPeriods")
public class FiscalPeriodController {
  private final FiscalPeriodService service;

  public FiscalPeriodController(FiscalPeriodService service) {
    this.service = service;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_finance.read')")
  public Page<FiscalPeriodResponse> list(PageRequest page) {
    return service.list(page);
  }

  @GetMapping("/{fiscalPeriod}")
  @PreAuthorize("hasAuthority('SCOPE_finance.read')")
  public FiscalPeriodResponse get(@PathVariable String fiscalPeriod) {
    return service.get(fiscalPeriod);
  }

  @PostMapping("/{fiscalPeriod}:close")
  @PreAuthorize(
      "hasAuthority('SCOPE_finance.close') and hasAnyRole('finance.controller','o2c.admin')")
  public FiscalPeriodResponse close(@PathVariable String fiscalPeriod) {
    return service.close(fiscalPeriod);
  }
}
