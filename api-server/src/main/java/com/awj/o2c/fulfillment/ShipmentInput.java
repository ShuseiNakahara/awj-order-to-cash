package com.awj.o2c.fulfillment;

import com.awj.o2c.common.Decimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record ShipmentInput(
    @NotBlank String salesOrder,
    @NotBlank String location,
    @NotNull LocalDate plannedShipDate,
    @NotEmpty @Size(max = 1000) List<@Valid Line> lines) {

  public record Line(@NotNull Integer orderLineNumber, @NotNull Decimal quantity) {}
}
