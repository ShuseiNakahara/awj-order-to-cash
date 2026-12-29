package com.awj.o2c.receivables;

import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Idempotency;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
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
public class ReceivablesController {
  private final ReceiptService service;
  private final Idempotency idempotency;

  public ReceivablesController(ReceiptService service, Idempotency idempotency) {
    this.service = service;
    this.idempotency = idempotency;
  }

  @PostMapping("/receipts")
  @PreAuthorize("hasAuthority('SCOPE_receivables.write') and hasAnyRole('ar.clerk','o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ReceiptInput in) {
    return idempotency.create(
        key,
        "POST",
        "/receipts",
        in,
        HttpStatus.CREATED,
        () -> {
          ReceiptResponse r = service.create(in);
          return new Idempotency.Created<>(r, r.name(), r.audit().rowVersion());
        });
  }

  @GetMapping("/receipts")
  @PreAuthorize("hasAuthority('SCOPE_receivables.read')")
  public Page<ReceiptResponse> list(PageRequest page) {
    return service.list(page);
  }

  @GetMapping("/receipts/{receipt}")
  @PreAuthorize("hasAuthority('SCOPE_receivables.read')")
  public ResponseEntity<ReceiptResponse> get(@PathVariable String receipt) {
    ReceiptResponse r = service.get(receipt);
    return ResponseEntity.ok().eTag(ETags.of(r.audit().rowVersion())).body(r);
  }

  @PostMapping("/receipts/{receipt}:identify")
  @PreAuthorize("hasAuthority('SCOPE_receivables.write') and hasAnyRole('ar.clerk','o2c.admin')")
  public ResponseEntity<ReceiptResponse> identify(
      @PathVariable String receipt,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody IdentifyInput in) {
    ReceiptResponse r = service.identify(receipt, ETags.parseIfMatch(ifMatch), in);
    return ResponseEntity.ok().eTag(ETags.of(r.audit().rowVersion())).body(r);
  }

  @PostMapping("/receipts/{receipt}:apply")
  @PreAuthorize("hasAuthority('SCOPE_receivables.write') and hasAnyRole('ar.clerk','o2c.admin')")
  public ResponseEntity<Object> apply(
      @PathVariable String receipt,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody ApplyInput in) {
    return idempotency.create(
        key,
        "POST",
        "/receipts/" + receipt + ":apply",
        in,
        HttpStatus.OK,
        () -> {
          ReceiptResponse r = service.apply(receipt, in);
          return new Idempotency.Created<>(r, null, r.audit().rowVersion());
        });
  }

  @GetMapping("/openItems")
  @PreAuthorize("hasAuthority('SCOPE_receivables.read')")
  public Page<OpenItem> openItems(PageRequest page) {
    return service.openItems(page);
  }

  @GetMapping("/openItems/{openItem}")
  @PreAuthorize("hasAuthority('SCOPE_receivables.read')")
  public OpenItem openItem(
      @PathVariable String openItem, @RequestParam(required = false) LocalDate asOf) {
    return service.openItem(openItem, asOf);
  }
}
