package com.awj.o2c.fulfillment;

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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FulfillmentController {

  public record DeliverInput(OffsetDateTime deliverTime) {}

  private final ShipmentService shipments;
  private final SalesReturnService returns;
  private final Idempotency idempotency;

  public FulfillmentController(
      ShipmentService shipments, SalesReturnService returns, Idempotency idempotency) {
    this.shipments = shipments;
    this.returns = returns;
    this.idempotency = idempotency;
  }

  private static ResponseEntity<ShipmentResponse> ok(ShipmentResponse s) {
    return ResponseEntity.ok().eTag(ETags.of(s.audit().rowVersion())).body(s);
  }

  private static ResponseEntity<SalesReturnResponse> ok(SalesReturnResponse r) {
    return ResponseEntity.ok().eTag(ETags.of(r.audit().rowVersion())).body(r);
  }

  @GetMapping("/shipments")
  @PreAuthorize("hasAuthority('SCOPE_shipments.read')")
  public Page<ShipmentResponse> list(PageRequest page) {
    return shipments.list(page);
  }

  @PostMapping("/shipments")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ShipmentInput in) {
    return idempotency.create(
        key,
        "POST",
        "/shipments",
        in,
        HttpStatus.CREATED,
        () -> {
          ShipmentResponse s = shipments.create(in);
          return new Idempotency.Created<>(s, s.name(), s.audit().rowVersion());
        });
  }

  @GetMapping("/shipments/{shipment}")
  @PreAuthorize("hasAuthority('SCOPE_shipments.read')")
  public ResponseEntity<ShipmentResponse> get(@PathVariable String shipment) {
    return ok(shipments.get(shipment));
  }

  @PostMapping("/shipments/{shipment}:ship")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<ShipmentResponse> ship(
      @PathVariable String shipment,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody ShipInput in) {
    return ok(shipments.ship(shipment, ETags.parseIfMatch(ifMatch), in));
  }

  @PostMapping("/shipments/{shipment}:deliver")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<ShipmentResponse> deliver(
      @PathVariable String shipment,
      @RequestHeader("If-Match") String ifMatch,
      @RequestBody(required = false) DeliverInput in) {
    return ok(
        shipments.deliver(
            shipment, ETags.parseIfMatch(ifMatch), in == null ? null : in.deliverTime()));
  }

  @PostMapping("/shipments/{shipment}:cancel")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<ShipmentResponse> cancel(
      @PathVariable String shipment, @RequestHeader("If-Match") String ifMatch) {
    return ok(shipments.cancel(shipment, ETags.parseIfMatch(ifMatch)));
  }

  @GetMapping("/salesReturns")
  @PreAuthorize("hasAuthority('SCOPE_shipments.read')")
  public Page<SalesReturnResponse> listReturns(PageRequest page) {
    return returns.list(page);
  }

  @PostMapping("/salesReturns")
  @PreAuthorize(
      "hasAuthority('SCOPE_orders.write') and hasAnyRole('sales.rep','sales.manager','o2c.admin')")
  public ResponseEntity<Object> createReturn(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody SalesReturnInput in) {
    return idempotency.create(
        key,
        "POST",
        "/salesReturns",
        in,
        HttpStatus.CREATED,
        () -> {
          SalesReturnResponse r = returns.create(in);
          return new Idempotency.Created<>(r, r.name(), r.audit().rowVersion());
        });
  }

  @GetMapping("/salesReturns/{salesReturn}")
  @PreAuthorize("hasAuthority('SCOPE_shipments.read')")
  public ResponseEntity<SalesReturnResponse> getReturn(@PathVariable String salesReturn) {
    return ok(returns.get(salesReturn));
  }

  @PostMapping("/salesReturns/{salesReturn}:receive")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<SalesReturnResponse> receive(
      @PathVariable String salesReturn,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody ReceiveInput in) {
    return ok(returns.receive(salesReturn, ETags.parseIfMatch(ifMatch), in));
  }

  @PostMapping("/salesReturns/{salesReturn}:reject")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<SalesReturnResponse> reject(
      @PathVariable String salesReturn, @RequestHeader("If-Match") String ifMatch) {
    return ok(returns.reject(salesReturn, ETags.parseIfMatch(ifMatch)));
  }
}
