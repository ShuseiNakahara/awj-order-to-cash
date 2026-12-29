package com.awj.o2c.fulfillment;

import com.awj.o2c.common.Decimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record SalesReturnInput(
    @NotBlank String shipment,
    @NotBlank @Pattern(regexp = "DEFECTIVE|DAMAGED_IN_TRANSIT|WRONG_ITEM|EXCESS_STOCK|OTHER")
        String reasonCode,
    @NotNull LocalDate requestedDate,
    @NotEmpty @Size(max = 1000) List<@Valid Line> lines) {

  public record Line(@NotNull Integer shipmentLineNumber, @NotNull Decimal quantity) {}
}
