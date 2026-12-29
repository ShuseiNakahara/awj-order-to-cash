package com.awj.o2c.billing;

import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;

record BillingRunCompleted(BillingRun billingRun) implements DomainEvent {
  @Override
  public String aggregateType() {
    return "BillingRun";
  }

  @Override
  public String aggregateId() {
    return billingRun.getRunNumber();
  }

  @Override
  public LocalDate businessDate() {
    return billingRun.getClosingDate();
  }

  @Override
  public Object payload() {
    return BillingRunResponse.of(billingRun);
  }
}
