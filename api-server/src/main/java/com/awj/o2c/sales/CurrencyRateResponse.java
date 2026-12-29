package com.awj.o2c.sales;

import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.ResourceType;
import java.time.LocalDate;

public record CurrencyRateResponse(
    String name,
    String baseCurrencyCode,
    String quoteCurrencyCode,
    LocalDate currencyRateDate,
    Decimal averageRate,
    Decimal endOfDayRate) {

  static CurrencyRateResponse of(CurrencyRate r) {
    String base = r.getFromCurrency().getCurrencyCode();
    return new CurrencyRateResponse(
        ResourceType.CURRENCY_RATE.nameOf(
            new CurrencyRateId(base, r.getCurrencyRateDate()).toString()),
        base,
        r.getToCurrency().getCurrencyCode(),
        r.getCurrencyRateDate(),
        Decimal.of(r.getAverageRate()),
        Decimal.of(r.getEndOfDayRate()));
  }
}
