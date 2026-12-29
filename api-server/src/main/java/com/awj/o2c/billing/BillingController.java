package com.awj.o2c.billing;

import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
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

  @GetMapping("/billingRuns")
  @PreAuthorize("hasAuthority('SCOPE_billing.read')")
  public Page<BillingRunResponse> listRuns(PageRequest page) {
    return billingRuns.list(page);
  }

  @PostMapping("/billingRuns")
  @PreAuthorize("hasAuthority('SCOPE_billing.run') and hasAnyRole('billing.clerk','o2c.admin')")
  public ResponseEntity<Object> run(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody BillingRunInput in) {
    return idempotency.create(
        key,
        "POST",
        "/billingRuns",
        in,
        HttpStatus.CREATED,
        () -> {
          BillingRunResponse r = billingRuns.run(in.closingDate());
          return new Idempotency.Created<>(r, r.name(), null);
        });
  }

  @GetMapping("/billingRuns/{billingRun}")
  @PreAuthorize("hasAuthority('SCOPE_billing.read')")
  public BillingRunResponse getRun(@PathVariable String billingRun) {
    return billingRuns.get(billingRun);
  }

  @GetMapping("/invoices")
  @PreAuthorize("hasAuthority('SCOPE_billing.read')")
  public Page<InvoiceResponse> list(PageRequest page) {
    return invoices.list(page);
  }

  @GetMapping("/invoices/{invoice}")
  @PreAuthorize("hasAuthority('SCOPE_billing.read')")
  public InvoiceResponse get(@PathVariable String invoice) {
    return invoices.get(invoice);
  }
}
