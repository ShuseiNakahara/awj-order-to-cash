package com.awj.o2c.billing;

import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BillingController {

  public record BillingRunInput(@NotNull LocalDate closingDate) {}

  private final BillingRunService billingRuns;
  private final InvoiceService invoices;
  private final Idempotency idempotency;

  public BillingController(
      BillingRunService billingRuns, InvoiceService invoices, Idempotency idempotency) {
    this.billingRuns = billingRuns;
    this.invoices = invoices;
    this.idempotency = idempotency;
  }

  @PostMapping("/billing-runs")
  @PreAuthorize("hasAuthority('SCOPE_billing.run') and hasAnyRole('billing.clerk','o2c.admin')")
  public ResponseEntity<Object> run(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody BillingRunInput in) {
    return idempotency.create(
        key,
        "POST",
        "/billing-runs",
        in,
        HttpStatus.ACCEPTED,
        () -> {
          BillingRunResponse r = billingRuns.run(in.closingDate());
          return new Idempotency.Created<>(r, "/api/v1/billing-runs/" + r.runNumber(), null);
        });
  }

  @GetMapping("/billing-runs/{runNumber}")
  @PreAuthorize("hasAuthority('SCOPE_billing.read')")
  public BillingRunResponse getRun(@PathVariable String runNumber) {
    return billingRuns.get(runNumber);
  }

  @GetMapping("/invoices")
  @PreAuthorize("hasAuthority('SCOPE_billing.read')")
  public Page<InvoiceResponse> list(
      @RequestParam(required = false) OffsetDateTime updatedSince,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit,
      @RequestParam(required = false) String accountNumber) {
    return invoices.list(new PageRequest(updatedSince, cursor, limit), accountNumber);
  }

  @GetMapping("/invoices/{invoiceNumber}")
  @PreAuthorize("hasAuthority('SCOPE_billing.read')")
  public ResponseEntity<InvoiceResponse> get(@PathVariable String invoiceNumber) {
    InvoiceResponse i = invoices.get(invoiceNumber);
    return ResponseEntity.ok().eTag(ETags.of(i.audit().rowVersion())).body(i);
  }
}
