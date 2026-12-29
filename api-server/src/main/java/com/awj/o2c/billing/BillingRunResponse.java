package com.awj.o2c.billing;

import com.awj.o2c.common.ResourceType;
import java.time.Instant;
import java.time.LocalDate;

public record BillingRunResponse(
    String name,
    LocalDate closingDate,
    BillingRunStatus state,
    int invoiceCount,
    Instant startTime,
    Instant completeTime) {

  static BillingRunResponse of(BillingRun r) {
    return new BillingRunResponse(
        ResourceType.BILLING_RUN.nameOf(r.getRunNumber()),
        r.getClosingDate(),
        r.getStatus(),
        r.getInvoiceCount(),
        r.getStartedAt(),
        r.getCompletedAt());
  }
}
