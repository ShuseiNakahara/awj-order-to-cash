package com.awj.o2c.sales;

import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CurrencyRateController {
  private final CurrencyRateService service;

  public CurrencyRateController(CurrencyRateService service) {
    this.service = service;
  }

  @GetMapping("/currencyRates")
  @PreAuthorize("hasAuthority('SCOPE_currency-rates.read')")
  public Page<CurrencyRateResponse> list(PageRequest page) {
    return service.list(page);
  }

  @GetMapping("/currencyRates/{currencyRate}")
  @PreAuthorize("hasAuthority('SCOPE_currency-rates.read')")
  public CurrencyRateResponse get(@PathVariable String currencyRate) {
    return service.get(currencyRate);
  }

  @PostMapping("/currencyRates:batchUpdate")
  @PreAuthorize(
      "hasAuthority('SCOPE_currency-rates.write') and hasAnyRole('finance.controller','o2c.admin')")
  public Map<String, List<CurrencyRateResponse>> batchUpdate(
      @Valid @RequestBody CurrencyRateBatch batch) {
    return Map.of("currencyRates", service.batchUpdate(batch));
  }
}
