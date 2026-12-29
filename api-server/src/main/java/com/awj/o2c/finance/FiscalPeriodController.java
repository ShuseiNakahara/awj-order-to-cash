package com.awj.o2c.finance;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FiscalPeriodController {
  private final FiscalPeriodService service;

  public FiscalPeriodController(FiscalPeriodService service) {
    this.service = service;
  }

  @GetMapping("/fiscal-periods")
  @PreAuthorize("hasAuthority('SCOPE_finance.read')")
  public Map<String, Object> list(@RequestParam(required = false) Integer fiscalYear) {
    return Map.of("items", service.list(fiscalYear));
  }

  @PostMapping("/fiscal-periods/{fiscalYear}/{fiscalPeriod}:close")
  @PreAuthorize(
      "hasAuthority('SCOPE_finance.close') and hasAnyRole('finance.controller','o2c.admin')")
  public ResponseEntity<Void> close(@PathVariable int fiscalYear, @PathVariable int fiscalPeriod) {
    service.close(fiscalYear, fiscalPeriod);
    return ResponseEntity.noContent().build();
  }
}
