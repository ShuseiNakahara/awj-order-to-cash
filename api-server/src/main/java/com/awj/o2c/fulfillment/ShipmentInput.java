package com.awj.o2c.fulfillment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

public record ShipmentInput(
    @NotBlank String salesOrderNumber,
    @NotBlank String locationCode,
    @NotNull LocalDate plannedShipDate,
    @NotEmpty List<@Valid Line> lines) {

  public record Line(@NotNull Integer orderLineNumber, @NotBlank String quantity) {}
}
