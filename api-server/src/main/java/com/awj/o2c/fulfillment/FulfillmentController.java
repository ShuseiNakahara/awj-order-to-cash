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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FulfillmentController {

  public record DeliverInput(OffsetDateTime deliveredAt) {}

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
  public Page<ShipmentResponse> list(
      @RequestParam(required = false) OffsetDateTime updatedSince,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return shipments.list(new PageRequest(updatedSince, cursor, limit));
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
          return new Idempotency.Created<>(
              s, "/api/v1/shipments/" + s.shipmentNumber(), s.audit().rowVersion());
        });
  }

  @GetMapping("/shipments/{shipmentNumber}")
  @PreAuthorize("hasAuthority('SCOPE_shipments.read')")
  public ResponseEntity<ShipmentResponse> get(@PathVariable String shipmentNumber) {
    return ok(shipments.get(shipmentNumber));
  }

  @PostMapping("/shipments/{shipmentNumber}:ship")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<ShipmentResponse> ship(
      @PathVariable String shipmentNumber,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody ShipInput in) {
    return ok(shipments.ship(shipmentNumber, ETags.parseIfMatch(ifMatch), in));
  }

  @PostMapping("/shipments/{shipmentNumber}:deliver")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<ShipmentResponse> deliver(
      @PathVariable String shipmentNumber,
      @RequestHeader("If-Match") String ifMatch,
      @RequestBody(required = false) DeliverInput in) {
    return ok(
        shipments.deliver(
            shipmentNumber, ETags.parseIfMatch(ifMatch), in == null ? null : in.deliveredAt()));
  }

  @PostMapping("/shipments/{shipmentNumber}:cancel")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<ShipmentResponse> cancel(
      @PathVariable String shipmentNumber, @RequestHeader("If-Match") String ifMatch) {
    return ok(shipments.cancel(shipmentNumber, ETags.parseIfMatch(ifMatch)));
  }

  @GetMapping("/sales-returns")
  @PreAuthorize("hasAuthority('SCOPE_shipments.read')")
  public Page<SalesReturnResponse> listReturns(
      @RequestParam(required = false) OffsetDateTime updatedSince,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return returns.list(new PageRequest(updatedSince, cursor, limit));
  }

  @PostMapping("/sales-returns")
  @PreAuthorize(
      "hasAuthority('SCOPE_orders.write') and hasAnyRole('sales.rep','sales.manager','o2c.admin')")
  public ResponseEntity<Object> createReturn(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody SalesReturnInput in) {
    return idempotency.create(
        key,
        "POST",
        "/sales-returns",
        in,
        HttpStatus.CREATED,
        () -> {
          SalesReturnResponse r = returns.create(in);
          return new Idempotency.Created<>(
              r, "/api/v1/sales-returns/" + r.returnNumber(), r.audit().rowVersion());
        });
  }

  @GetMapping("/sales-returns/{returnNumber}")
  @PreAuthorize("hasAuthority('SCOPE_shipments.read')")
  public ResponseEntity<SalesReturnResponse> getReturn(@PathVariable String returnNumber) {
    return ok(returns.get(returnNumber));
  }

  @PostMapping("/sales-returns/{returnNumber}:receive")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<SalesReturnResponse> receive(
      @PathVariable String returnNumber,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody ReceiveInput in) {
    return ok(returns.receive(returnNumber, ETags.parseIfMatch(ifMatch), in));
  }

  @PostMapping("/sales-returns/{returnNumber}:reject")
  @PreAuthorize(
      "hasAuthority('SCOPE_shipments.write') and hasAnyRole('warehouse.operator','o2c.admin')")
  public ResponseEntity<SalesReturnResponse> reject(
      @PathVariable String returnNumber, @RequestHeader("If-Match") String ifMatch) {
    return ok(returns.reject(returnNumber, ETags.parseIfMatch(ifMatch)));
  }
}
