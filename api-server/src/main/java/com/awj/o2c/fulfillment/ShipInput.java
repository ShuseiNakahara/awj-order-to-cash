package com.awj.o2c.fulfillment;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record ShipInput(
    @NotNull LocalDate shipDate,
    OffsetDateTime pickTime,
    OffsetDateTime shipTime,
    String shipMethod,
    String trackingNumber) {}
