package com.awj.o2c.fulfillment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

public record ReceiveInput(
    @NotNull LocalDate receivedDate,
    @Pattern(regexp = "RESTOCK|SCRAP|RETURN_TO_VENDOR") String disposition) {}
