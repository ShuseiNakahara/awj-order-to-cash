package com.awj.o2c.sales;

import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/price-lists/{priceListCode}/prices")
public class PriceController {
  private final PriceService service;
  private final Idempotency idempotency;

  public PriceController(PriceService service, Idempotency idempotency) {
    this.service = service;
    this.idempotency = idempotency;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Page<PriceResponse> list(
      @PathVariable String priceListCode,
      @RequestParam(required = false) LocalDate asOf,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.list(priceListCode, asOf, cursor, limit);
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> revise(
      @PathVariable String priceListCode,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody PriceRevisionInput in) {
    return idempotency.create(
        key,
        "POST",
        "/price-lists/" + priceListCode + "/prices",
        in,
        HttpStatus.CREATED,
        () ->
            new Idempotency.Created<>(
                Map.of("items", service.revise(priceListCode, in)), null, null));
  }
}
