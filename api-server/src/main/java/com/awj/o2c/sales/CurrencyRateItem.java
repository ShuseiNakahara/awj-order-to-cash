package com.awj.o2c.sales;

import com.awj.o2c.common.Decimals;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

public record CurrencyRateItem(
    @NotNull LocalDate currencyRateDate,
    @NotBlank String fromCurrencyCode,
    @NotNull @Pattern(regexp = "JPY") String toCurrencyCode,
    @NotBlank String averageRate,
    @NotBlank String endOfDayRate) {

  static CurrencyRateItem of(CurrencyRate r) {
    return new CurrencyRateItem(
        r.getCurrencyRateDate(),
        r.getFromCurrency().getCurrencyCode(),
        r.getToCurrency().getCurrencyCode(),
        Decimals.str(r.getAverageRate()),
        Decimals.str(r.getEndOfDayRate()));
  }
}
