package com.awj.o2c.finance;

import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;

public record FiscalPeriodClosed(int fiscalYear, int fiscalPeriod) implements DomainEvent {
  @Override
  public String aggregateType() {
    return "FiscalPeriod";
  }

  @Override
  public String aggregateId() {
    return fiscalYear + "-" + fiscalPeriod;
  }

  @Override
  public LocalDate businessDate() {
    return BusinessCalendar.today();
  }

  @Override
  public Object payload() {
    return DomainEvent.fields("fiscalYear", fiscalYear, "fiscalPeriod", fiscalPeriod);
  }
}
