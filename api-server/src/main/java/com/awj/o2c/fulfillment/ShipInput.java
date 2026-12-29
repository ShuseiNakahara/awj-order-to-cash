package com.awj.o2c.fulfillment;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record ShipInput(
    @NotNull LocalDate shipDate,
    OffsetDateTime pickedAt,
    OffsetDateTime shippedAt,
    String shipMethodCode,
    String trackingNumber) {}
