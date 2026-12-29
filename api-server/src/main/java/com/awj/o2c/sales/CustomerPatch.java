package com.awj.o2c.sales;

import jakarta.validation.constraints.Pattern;
import java.util.Objects;
import java.util.stream.Stream;

public record CustomerPatch(
    String name,
    String territoryCode,
    String salesPersonNumber,
    String priceListCode,
    String paymentTermCode,
    String creditLimitJpy,
    @Pattern(regexp = "ACTIVE|ON_HOLD|BLOCKED") String creditStatus,
    Boolean isActive) {

  boolean changesCredit() {
    return creditLimitJpy != null || creditStatus != null;
  }

  boolean changesTerms() {
    return Stream.of(
            name, territoryCode, salesPersonNumber, priceListCode, paymentTermCode, isActive)
        .anyMatch(Objects::nonNull);
  }
}
