package com.awj.o2c.production;

import java.time.LocalDate;

public record ProductPatch(
    String name,
    String listPrice,
    String standardCost,
    LocalDate effectiveDate,
    LocalDate sellEndDate,
    LocalDate discontinuedDate) {}
