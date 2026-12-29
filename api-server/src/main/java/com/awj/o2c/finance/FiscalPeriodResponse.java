package com.awj.o2c.finance;

import com.awj.o2c.common.ResourceType;
import java.time.LocalDate;

public record FiscalPeriodResponse(
    String name,
    int fiscalYear,
    int periodNumber,
    LocalDate firstDate,
    LocalDate lastDate,
    FiscalPeriodStatus state) {

  static FiscalPeriodResponse of(FiscalPeriod p) {
    return new FiscalPeriodResponse(
        ResourceType.FISCAL_PERIOD.nameOf(p.getCode()),
        p.getFiscalYear(),
        p.getFiscalPeriod(),
        p.getStartDate(),
        p.getEndDate(),
        p.getStatus());
  }
}
