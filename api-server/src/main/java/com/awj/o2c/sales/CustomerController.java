package com.awj.o2c.sales;

import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.sales.CustomerService.Customer;
import com.awj.o2c.sales.CustomerService.CustomerInput;
import com.awj.o2c.sales.CustomerService.CustomerPatch;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/customers")
public class CustomerController {
    private final CustomerService service;
    private final Idempotency idempotency;

    public CustomerController(CustomerService service, Idempotency idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SCOPE_customers.read')")
    public Page<Customer> list(@RequestParam(required = false) OffsetDateTime updatedSince,
                               @RequestParam(required = false) String cursor,
                               @RequestParam(required = false) Integer limit,
                               @RequestParam(required = false) String territoryCode) {
        return service.list(updatedSince, cursor, limit, territoryCode);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('SCOPE_customers.write') and hasAnyRole('sales.manager','o2c.admin')")
    public ResponseEntity<Object> create(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CustomerInput in) {
        return idempotency.create(key, "POST", "/customers", in, HttpStatus.CREATED, () -> {
            Customer c = service.create(in);
            return new Idempotency.Created<>(c, "/api/v1/customers/" + c.accountNumber(), (long) c.audit().rowVersion());
        });
    }

    @GetMapping("/{accountNumber}")
    @PreAuthorize("hasAuthority('SCOPE_customers.read')")
    public ResponseEntity<Customer> get(@PathVariable String accountNumber) {
        Customer c = service.get(accountNumber);
        return ResponseEntity.ok().eTag(ETags.of(c.audit().rowVersion())).body(c);
    }

    @PatchMapping(path = "/{accountNumber}", consumes = {"application/merge-patch+json", "application/json"})
    @PreAuthorize("hasAuthority('SCOPE_customers.write') and hasAnyRole('sales.manager','credit.controller','o2c.admin')")
    public ResponseEntity<Customer> patch(@PathVariable String accountNumber, @RequestHeader("If-Match") String ifMatch,
                                          @Valid @RequestBody CustomerPatch patch) {
        Customer c = service.patch(accountNumber, ETags.parseIfMatch(ifMatch), patch);
        return ResponseEntity.ok().eTag(ETags.of(c.audit().rowVersion())).body(c);
    }
}
