package com.awj.o2c.billing;

import java.time.Instant;
import java.time.LocalDate;

public record BillingRunResponse(
    String runNumber,
    LocalDate closingDate,
    BillingRunStatus status,
    int invoiceCount,
    Instant startedAt,
    Instant completedAt) {

  static BillingRunResponse of(BillingRun r) {
    return new BillingRunResponse(
        r.getRunNumber(),
        r.getClosingDate(),
        r.getStatus(),
        r.getInvoiceCount(),
        r.getStartedAt(),
        r.getCompletedAt());
  }
}
