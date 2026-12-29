package com.awj.o2c.sales;

import com.awj.o2c.common.Idempotency;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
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
import org.springframework.web.bind.annotation.RestController;

/** 最も有利な特売は受注の側で選択する ({@link SalesOrderService} を参照)。 */
@RestController
@RequestMapping("/special-offers")
public class SpecialOfferController {
  public record SpecialOfferProducts(@NotEmpty List<@NotBlank String> productNumbers) {}

  private final SpecialOfferService service;
  private final Idempotency idempotency;

  public SpecialOfferController(SpecialOfferService service, Idempotency idempotency) {
    this.service = service;
    this.idempotency = idempotency;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> list() {
    return Map.of("items", service.list());
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody SpecialOfferInput in) {
    return idempotency.create(
        key,
        "POST",
        "/special-offers",
        in,
        HttpStatus.CREATED,
        () -> new Idempotency.Created<>(service.create(in), null, null));
  }

  @PostMapping("/{specialOfferCode}/products")
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> addProducts(
      @PathVariable String specialOfferCode,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody SpecialOfferProducts in) {
    return idempotency.create(
        key,
        "POST",
        "/special-offers/" + specialOfferCode + "/products",
        in,
        HttpStatus.CREATED,
        () ->
            new Idempotency.Created<>(
                service.addProducts(specialOfferCode, in.productNumbers()), null, null));
  }
}
