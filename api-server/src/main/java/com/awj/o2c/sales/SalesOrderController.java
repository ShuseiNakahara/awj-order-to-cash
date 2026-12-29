package com.awj.o2c.sales;

import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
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

@RestController
@RequestMapping("/salesOrders")
public class SalesOrderController {

  public record CancelInput(
      @NotBlank
          @Pattern(
              regexp =
                  "CUSTOMER_REQUEST|CREDIT_REJECTED|OUT_OF_STOCK|DUPLICATE|PRICE_DISPUTE|OTHER")
          String reasonCode) {}

  private final SalesOrderService service;
  private final Idempotency idempotency;

  public SalesOrderController(SalesOrderService service, Idempotency idempotency) {
    this.service = service;
    this.idempotency = idempotency;
  }

  private static ResponseEntity<SalesOrderResponse> ok(SalesOrderResponse o) {
    return ResponseEntity.ok().eTag(ETags.of(o.audit().rowVersion())).body(o);
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_orders.read')")
  public Page<SalesOrderResponse> list(PageRequest page) {
    return service.list(page);
  }

  @PostMapping
  @PreAuthorize(
      "hasAuthority('SCOPE_orders.write') and hasAnyRole('sales.rep','sales.manager','o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody SalesOrderInput in) {
    return idempotency.create(
        key,
        "POST",
        "/salesOrders",
        in,
        HttpStatus.CREATED,
        () -> {
          SalesOrderResponse o = service.create(in);
          return new Idempotency.Created<>(o, o.name(), o.audit().rowVersion());
        });
  }

  @GetMapping("/{salesOrder}")
  @PreAuthorize("hasAuthority('SCOPE_orders.read')")
  public ResponseEntity<SalesOrderResponse> get(@PathVariable String salesOrder) {
    return ok(service.get(salesOrder));
  }

  @PostMapping("/{salesOrder}:confirm")
  @PreAuthorize(
      "hasAuthority('SCOPE_orders.write') and hasAnyRole('sales.rep','sales.manager','o2c.admin')")
  public ResponseEntity<SalesOrderResponse> confirm(
      @PathVariable String salesOrder, @RequestHeader("If-Match") String ifMatch) {
    return ok(service.confirm(salesOrder, ETags.parseIfMatch(ifMatch)));
  }

  @PostMapping("/{salesOrder}:releaseCreditHold")
  @PreAuthorize(
      "hasAuthority('SCOPE_credit.approve') and hasAnyRole('credit.controller','o2c.admin')")
  public ResponseEntity<SalesOrderResponse> release(
      @PathVariable String salesOrder, @RequestHeader("If-Match") String ifMatch) {
    return ok(service.releaseCreditHold(salesOrder, ETags.parseIfMatch(ifMatch)));
  }

  @PostMapping("/{salesOrder}:cancel")
  @PreAuthorize(
      "hasAuthority('SCOPE_orders.write') and hasAnyRole('sales.rep','sales.manager','credit.controller','o2c.admin')")
  public ResponseEntity<SalesOrderResponse> cancel(
      @PathVariable String salesOrder,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody CancelInput in) {
    return ok(
        service.cancel(
            salesOrder, ETags.parseIfMatch(ifMatch), CancelReason.valueOf(in.reasonCode())));
  }
}
