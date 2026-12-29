package com.awj.o2c.finance;

import java.time.LocalDate;

public record FiscalPeriodResponse(
    int fiscalYear,
    int fiscalPeriod,
    LocalDate startDate,
    LocalDate endDate,
    FiscalPeriodStatus status) {

  static FiscalPeriodResponse of(FiscalPeriod p) {
    return new FiscalPeriodResponse(
        p.getFiscalYear(), p.getFiscalPeriod(), p.getStartDate(), p.getEndDate(), p.getStatus());
  }
}
