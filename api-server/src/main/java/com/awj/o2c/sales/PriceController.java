package com.awj.o2c.sales;

import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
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
@RequestMapping("/priceLists")
public class PriceController {
  private final PriceService service;
  private final Idempotency idempotency;

  public PriceController(PriceService service, Idempotency idempotency) {
    this.service = service;
    this.idempotency = idempotency;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Page<PriceListResponse> priceLists(PageRequest page) {
    return service.priceLists(page);
  }

  @GetMapping("/{priceList}")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public PriceListResponse priceList(@PathVariable String priceList) {
    return service.priceList(priceList);
  }

  @GetMapping("/{priceList}/prices")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Page<PriceResponse> list(@PathVariable String priceList, PageRequest page) {
    return service.list(priceList, page);
  }

  @GetMapping("/{priceList}/prices/{price}")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public PriceResponse get(
      @PathVariable String priceList,
      @PathVariable String price,
      @RequestParam(required = false) LocalDate asOf) {
    return service.get(priceList, price, asOf);
  }

  @PostMapping("/{priceList}/prices:revise")
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> revise(
      @PathVariable String priceList,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody PriceRevisionInput in) {
    return idempotency.create(
        key,
        "POST",
        "/priceLists/" + priceList + "/prices:revise",
        in,
        HttpStatus.OK,
        () ->
            new Idempotency.Created<>(Map.of("prices", service.revise(priceList, in)), null, null));
  }
}
