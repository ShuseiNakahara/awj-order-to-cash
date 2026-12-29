package com.awj.o2c.sales;

import com.awj.o2c.common.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record PriceRevisionInput(
    @NotNull LocalDate firstDate, @NotEmpty @Size(max = 1000) List<@Valid Price> prices) {
  public record Price(@NotNull String product, @NotNull Money unitPrice) {}
}
