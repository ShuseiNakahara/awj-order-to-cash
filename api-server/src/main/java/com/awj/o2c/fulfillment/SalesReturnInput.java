package com.awj.o2c.fulfillment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;

public record SalesReturnInput(
    @NotBlank String shipmentNumber,
    @NotBlank @Pattern(regexp = "DEFECTIVE|DAMAGED_IN_TRANSIT|WRONG_ITEM|EXCESS_STOCK|OTHER")
        String reasonCode,
    @NotNull LocalDate requestedDate,
    @NotEmpty List<@Valid Line> lines) {

  public record Line(@NotNull Integer shipmentLineNumber, @NotBlank String quantity) {}
}
