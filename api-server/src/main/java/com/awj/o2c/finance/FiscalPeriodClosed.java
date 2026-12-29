package com.awj.o2c.finance;

import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;

/** 月次締め。内容は会計期間の表現と同じである。 */
public record FiscalPeriodClosed(FiscalPeriod period) implements DomainEvent {
  @Override
  public String aggregateType() {
    return "FiscalPeriod";
  }

  @Override
  public String aggregateId() {
    return period.getFiscalYear() + "-" + period.getFiscalPeriod();
  }

  @Override
  public LocalDate businessDate() {
    return BusinessCalendar.today();
  }

  @Override
  public Object payload() {
    return FiscalPeriodResponse.of(period);
  }
}
