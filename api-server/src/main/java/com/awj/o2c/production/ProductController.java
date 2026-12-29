package com.awj.o2c.production;

import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/products")
public class ProductController {
  private final ProductService service;
  private final Idempotency idempotency;

  public ProductController(ProductService service, Idempotency idempotency) {
    this.service = service;
    this.idempotency = idempotency;
  }

  private static ResponseEntity<ProductResponse> ok(ProductResponse p) {
    return ResponseEntity.ok().eTag(ETags.of(p.audit().rowVersion())).body(p);
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Page<ProductResponse> list(
      @RequestParam(required = false) OffsetDateTime updatedSince,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.list(new PageRequest(updatedSince, cursor, limit));
  }

  @GetMapping("/{productNumber}")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public ResponseEntity<ProductResponse> get(@PathVariable String productNumber) {
    return ok(service.get(productNumber));
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasRole('o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ProductInput in) {
    return idempotency.create(
        key,
        "POST",
        "/products",
        in,
        HttpStatus.CREATED,
        () -> {
          ProductResponse p = service.create(in);
          return new Idempotency.Created<>(
              p, "/api/v1/products/" + p.productNumber(), p.audit().rowVersion());
        });
  }

  @PatchMapping(
      path = "/{productNumber}",
      consumes = {"application/merge-patch+json", "application/json"})
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasRole('o2c.admin')")
  public ResponseEntity<ProductResponse> patch(
      @PathVariable String productNumber,
      @RequestHeader("If-Match") String ifMatch,
      @RequestBody ProductPatch patch) {
    return ok(service.update(productNumber, ETags.parseIfMatch(ifMatch), patch));
  }
}
