package com.awj.o2c.sales;

import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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

/** 最も有利な特売は受注の側で選択する ({@link SalesOrderService} を参照)。 */
@RestController
@RequestMapping("/specialOffers")
public class SpecialOfferController {
  public record AddProductInput(@NotNull String product) {}

  private final SpecialOfferService service;
  private final Idempotency idempotency;

  public SpecialOfferController(SpecialOfferService service, Idempotency idempotency) {
    this.service = service;
    this.idempotency = idempotency;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Page<SpecialOfferResponse> list(PageRequest page) {
    return service.list(page);
  }

  @GetMapping("/{specialOffer}")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public SpecialOfferResponse get(@PathVariable String specialOffer) {
    return service.get(specialOffer);
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestParam String specialOfferId,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody SpecialOfferInput in) {
    return idempotency.create(
        key,
        "POST",
        "/specialOffers?specialOfferId=" + specialOfferId,
        in,
        HttpStatus.CREATED,
        () -> {
          SpecialOfferResponse o = service.create(specialOfferId, in);
          return new Idempotency.Created<>(o, o.name(), null);
        });
  }

  @PostMapping("/{specialOffer}:addProduct")
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> addProduct(
      @PathVariable String specialOffer,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody AddProductInput in) {
    return idempotency.create(
        key,
        "POST",
        "/specialOffers/" + specialOffer + ":addProduct",
        in,
        HttpStatus.OK,
        () ->
            new Idempotency.Created<>(service.addProduct(specialOffer, in.product()), null, null));
  }
}
