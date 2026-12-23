package com.awj.o2c.receivables;

import com.awj.o2c.common.*;
import com.awj.o2c.receivables.ReceiptService.*;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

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
    public ResponseEntity<Object> create(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ReceiptInput in) {
        return idempotency.create(key, "POST", "/receipts", in, HttpStatus.CREATED, () -> {
            Receipt r = service.create(in);
            return new Idempotency.Created<>(r, "/api/v1/receipts/" + r.receiptNumber(), (long) r.audit().rowVersion());
        });
    }

    @GetMapping("/receipts")
    @PreAuthorize("hasAuthority('SCOPE_receivables.read')")
    public Page<Receipt> list(@RequestParam(required = false) OffsetDateTime updatedSince,
                              @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        return service.list(updatedSince, cursor, limit);
    }

    @GetMapping("/receipts/{receiptNumber}")
    @PreAuthorize("hasAuthority('SCOPE_receivables.read')")
    public ResponseEntity<Receipt> get(@PathVariable String receiptNumber) {
        Receipt r = service.get(receiptNumber);
        return ResponseEntity.ok().eTag(ETags.of(r.audit().rowVersion())).body(r);
    }

    @PostMapping("/receipts/{receiptNumber}:identify")
    @PreAuthorize("hasAuthority('SCOPE_receivables.write') and hasAnyRole('ar.clerk','o2c.admin')")
    public ResponseEntity<Receipt> identify(@PathVariable String receiptNumber, @RequestHeader("If-Match") String ifMatch,
                                            @Valid @RequestBody IdentifyInput in) {
        Receipt r = service.identify(receiptNumber, ETags.parseIfMatch(ifMatch), in);
        return ResponseEntity.ok().eTag(ETags.of(r.audit().rowVersion())).body(r);
    }

    @PostMapping("/receipts/{receiptNumber}/applications")
    @PreAuthorize("hasAuthority('SCOPE_receivables.write') and hasAnyRole('ar.clerk','o2c.admin')")
    public ResponseEntity<Object> apply(@PathVariable String receiptNumber, @RequestHeader("Idempotency-Key") String key,
                                        @Valid @RequestBody ApplyInput in) {
        return idempotency.create(key, "POST", "/receipts/" + receiptNumber + "/applications", in, HttpStatus.CREATED, () -> {
            Receipt r = service.apply(receiptNumber, in);
            return new Idempotency.Created<>(r, null, (long) r.audit().rowVersion());
        });
    }

    @GetMapping("/receivables/open-items")
    @PreAuthorize("hasAuthority('SCOPE_receivables.read')")
    public Map<String, Object> openItems(@RequestParam(required = false) String accountNumber,
                                         @RequestParam(required = false) LocalDate asOf,
                                         @RequestParam(required = false) String cursor,
                                         @RequestParam(required = false) Integer limit) {
        return service.openItems(accountNumber, asOf, cursor, limit);
    }
}
