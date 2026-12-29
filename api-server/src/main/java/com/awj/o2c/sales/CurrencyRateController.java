package com.awj.o2c.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/currency-rates")
public class CurrencyRateController {
  public record CurrencyRates(@NotEmpty List<@Valid CurrencyRateItem> items) {}

  private final CurrencyRateService service;

  public CurrencyRateController(CurrencyRateService service) {
    this.service = service;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_currency-rates.read')")
  public Map<String, Object> list(
      @RequestParam(required = false) String fromCurrencyCode,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to) {
    return Map.of("items", service.list(fromCurrencyCode, from, to));
  }

  @PutMapping
  @PreAuthorize(
      "hasAuthority('SCOPE_currency-rates.write') and hasAnyRole('finance.controller','o2c.admin')")
  public ResponseEntity<Void> put(@Valid @RequestBody CurrencyRates in) {
    service.put(in.items());
    return ResponseEntity.noContent().build();
  }
}
