package com.awj.o2c.sales;

import com.awj.o2c.common.Decimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 為替レートの一括更新。
 *
 * @param allowMissing true の場合、存在しないレートを作成する
 */
public record CurrencyRateBatch(
    Boolean allowMissing, @NotEmpty @Size(max = 1000) List<@Valid Update> requests) {

  public record Update(@NotNull @Valid Rate currencyRate) {}

  public record Rate(
      @NotNull String name, @NotNull Decimal averageRate, @NotNull Decimal endOfDayRate) {}
}
