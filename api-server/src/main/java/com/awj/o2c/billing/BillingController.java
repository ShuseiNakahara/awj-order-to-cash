package com.awj.o2c.billing;

import com.awj.o2c.billing.BillingService.BillingRun;
import com.awj.o2c.billing.BillingService.Invoice;
import com.awj.o2c.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class BillingController {

    public record BillingRunInput(@NotNull LocalDate closingDate) {}

    private final BillingService service;
    private final Idempotency idempotency;

    public BillingController(BillingService service, Idempotency idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    @PostMapping("/billing-runs")
    @PreAuthorize("hasAuthority('SCOPE_billing.run') and hasAnyRole('billing.clerk','o2c.admin')")
    public ResponseEntity<Object> run(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody BillingRunInput in) {
        return idempotency.create(key, "POST", "/billing-runs", in, HttpStatus.ACCEPTED, () -> {
            BillingRun r = service.run(in.closingDate());
            return new Idempotency.Created<>(r, "/api/v1/billing-runs/" + r.runNumber(), null);
        });
    }

    @GetMapping("/billing-runs/{runNumber}")
    @PreAuthorize("hasAuthority('SCOPE_billing.read')")
    public BillingRun getRun(@PathVariable String runNumber) {
        return service.getRun(runNumber);
    }

    @GetMapping("/invoices")
    @PreAuthorize("hasAuthority('SCOPE_billing.read')")
    public Page<Invoice> list(@RequestParam(required = false) OffsetDateTime updatedSince,
                              @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit,
                              @RequestParam(required = false) String accountNumber) {
        return service.list(updatedSince, cursor, limit, accountNumber);
    }

    @GetMapping("/invoices/{invoiceNumber}")
    @PreAuthorize("hasAuthority('SCOPE_billing.read')")
    public ResponseEntity<Invoice> get(@PathVariable String invoiceNumber) {
        Invoice i = service.get(invoiceNumber);
        return ResponseEntity.ok().eTag(ETags.of(i.audit().rowVersion())).body(i);
    }
}
