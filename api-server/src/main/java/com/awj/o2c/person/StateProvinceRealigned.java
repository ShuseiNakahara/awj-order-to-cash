package com.awj.o2c.person;

import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;

public record StateProvinceRealigned(StateProvince stateProvince) implements DomainEvent {
  @Override
  public String aggregateType() {
    return "StateProvince";
  }

  @Override
  public String aggregateId() {
    return stateProvince.getKey();
  }

  @Override
  public LocalDate businessDate() {
    return BusinessCalendar.today();
  }

  @Override
  public Object payload() {
    return StateProvinceResponse.of(stateProvince);
  }
}
