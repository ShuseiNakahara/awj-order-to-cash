package com.awj.o2c.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

public record PriceRevisionInput(@NotNull LocalDate startDate, @NotEmpty List<@Valid Item> items) {

  public record Item(@NotBlank String productNumber, @NotBlank String unitPrice) {}
}
