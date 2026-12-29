package com.awj.o2c.sales;

import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
@RequestMapping("/sales-orders")
public class SalesOrderController {

  public record CancelInput(
      @NotBlank
          @Pattern(
              regexp =
                  "CUSTOMER_REQUEST|CREDIT_REJECTED|OUT_OF_STOCK|DUPLICATE|PRICE_DISPUTE|OTHER")
          String reasonCode,
      String note) {}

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
  public Page<SalesOrderResponse> list(
      @RequestParam(required = false) OffsetDateTime updatedSince,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit,
      @RequestParam(required = false) String accountNumber,
      @RequestParam(required = false) SalesOrderStatus status,
      @RequestParam(required = false) LocalDate orderDateFrom,
      @RequestParam(required = false) LocalDate orderDateTo) {
    return service.list(
        new PageRequest(updatedSince, cursor, limit),
        accountNumber,
        status,
        orderDateFrom,
        orderDateTo);
  }

  @PostMapping
  @PreAuthorize(
      "hasAuthority('SCOPE_orders.write') and hasAnyRole('sales.rep','sales.manager','o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody SalesOrderInput in) {
    return idempotency.create(
        key,
        "POST",
        "/sales-orders",
        in,
        HttpStatus.CREATED,
        () -> {
          SalesOrderResponse o = service.create(in);
          return new Idempotency.Created<>(
              o, "/api/v1/sales-orders/" + o.salesOrderNumber(), o.audit().rowVersion());
        });
  }

  @GetMapping("/{salesOrderNumber}")
  @PreAuthorize("hasAuthority('SCOPE_orders.read')")
  public ResponseEntity<SalesOrderResponse> get(@PathVariable String salesOrderNumber) {
    return ok(service.get(salesOrderNumber));
  }

  @PostMapping("/{salesOrderNumber}:confirm")
  @PreAuthorize(
      "hasAuthority('SCOPE_orders.write') and hasAnyRole('sales.rep','sales.manager','o2c.admin')")
  public ResponseEntity<SalesOrderResponse> confirm(
      @PathVariable String salesOrderNumber, @RequestHeader("If-Match") String ifMatch) {
    return ok(service.confirm(salesOrderNumber, ETags.parseIfMatch(ifMatch)));
  }

  @PostMapping("/{salesOrderNumber}:release-credit-hold")
  @PreAuthorize(
      "hasAuthority('SCOPE_credit.approve') and hasAnyRole('credit.controller','o2c.admin')")
  public ResponseEntity<SalesOrderResponse> release(
      @PathVariable String salesOrderNumber, @RequestHeader("If-Match") String ifMatch) {
    return ok(service.releaseCreditHold(salesOrderNumber, ETags.parseIfMatch(ifMatch)));
  }

  @PostMapping("/{salesOrderNumber}:cancel")
  @PreAuthorize(
      "hasAuthority('SCOPE_orders.write') and hasAnyRole('sales.rep','sales.manager','credit.controller','o2c.admin')")
  public ResponseEntity<SalesOrderResponse> cancel(
      @PathVariable String salesOrderNumber,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody CancelInput in) {
    return ok(
        service.cancel(
            salesOrderNumber, ETags.parseIfMatch(ifMatch), CancelReason.valueOf(in.reasonCode())));
  }
}
