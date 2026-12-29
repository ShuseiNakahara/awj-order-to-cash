package com.awj.o2c.production;

import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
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
import tools.jackson.databind.node.ObjectNode;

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
  public Page<ProductResponse> list(PageRequest page) {
    return service.list(page);
  }

  @GetMapping("/{product}")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public ResponseEntity<ProductResponse> get(@PathVariable String product) {
    return ok(service.get(product));
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasRole('o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestParam String productId,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody ProductInput in) {
    return idempotency.create(
        key,
        "POST",
        "/products?productId=" + productId,
        in,
        HttpStatus.CREATED,
        () -> {
          ProductResponse p = service.create(productId, in);
          return new Idempotency.Created<>(p, p.name(), p.audit().rowVersion());
        });
  }

  @PatchMapping(path = "/{product}", consumes = "application/merge-patch+json")
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasRole('o2c.admin')")
  public ResponseEntity<ProductResponse> patch(
      @PathVariable String product,
      @RequestHeader("If-Match") String ifMatch,
      @RequestBody ObjectNode patch) {
    return ok(service.update(product, ETags.parseIfMatch(ifMatch), patch));
  }

  @PostMapping("/{product}:revisePrice")
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasRole('o2c.admin')")
  public ResponseEntity<ProductResponse> revisePrice(
      @PathVariable String product,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody ProductPriceRevision in) {
    return ok(service.revisePrice(product, ETags.parseIfMatch(ifMatch), in));
  }
}
