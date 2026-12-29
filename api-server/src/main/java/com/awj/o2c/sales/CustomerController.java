package com.awj.o2c.sales;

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
@RequestMapping("/customers")
public class CustomerController {
  private final CustomerService service;
  private final Idempotency idempotency;

  public CustomerController(CustomerService service, Idempotency idempotency) {
    this.service = service;
    this.idempotency = idempotency;
  }

  private static ResponseEntity<CustomerResponse> ok(CustomerResponse c) {
    return ResponseEntity.ok().eTag(ETags.of(c.audit().rowVersion())).body(c);
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_customers.read')")
  public Page<CustomerResponse> list(PageRequest page) {
    return service.list(page);
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_customers.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestParam String customerId,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody CustomerInput in) {
    return idempotency.create(
        key,
        "POST",
        "/customers?customerId=" + customerId,
        in,
        HttpStatus.CREATED,
        () -> {
          CustomerResponse c = service.create(customerId, in);
          return new Idempotency.Created<>(c, c.name(), c.audit().rowVersion());
        });
  }

  @GetMapping("/{customer}")
  @PreAuthorize("hasAuthority('SCOPE_customers.read')")
  public ResponseEntity<CustomerResponse> get(@PathVariable String customer) {
    return ok(service.get(customer));
  }

  @PatchMapping(path = "/{customer}", consumes = "application/merge-patch+json")
  @PreAuthorize(
      "hasAuthority('SCOPE_customers.write') and hasAnyRole('sales.manager','credit.controller','o2c.admin')")
  public ResponseEntity<CustomerResponse> patch(
      @PathVariable String customer,
      @RequestHeader("If-Match") String ifMatch,
      @RequestBody ObjectNode patch) {
    return ok(service.update(customer, ETags.parseIfMatch(ifMatch), patch));
  }

  @PostMapping("/{customer}:holdCredit")
  @PreAuthorize(
      "hasAuthority('SCOPE_customers.write') and hasAnyRole('credit.controller','o2c.admin')")
  public ResponseEntity<CustomerResponse> holdCredit(
      @PathVariable String customer, @RequestHeader("If-Match") String ifMatch) {
    return ok(service.holdCredit(customer, ETags.parseIfMatch(ifMatch)));
  }

  @PostMapping("/{customer}:blockCredit")
  @PreAuthorize(
      "hasAuthority('SCOPE_customers.write') and hasAnyRole('credit.controller','o2c.admin')")
  public ResponseEntity<CustomerResponse> blockCredit(
      @PathVariable String customer, @RequestHeader("If-Match") String ifMatch) {
    return ok(service.blockCredit(customer, ETags.parseIfMatch(ifMatch)));
  }

  @PostMapping("/{customer}:restoreCredit")
  @PreAuthorize(
      "hasAuthority('SCOPE_customers.write') and hasAnyRole('credit.controller','o2c.admin')")
  public ResponseEntity<CustomerResponse> restoreCredit(
      @PathVariable String customer, @RequestHeader("If-Match") String ifMatch) {
    return ok(service.restoreCredit(customer, ETags.parseIfMatch(ifMatch)));
  }
}
