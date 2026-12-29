package com.awj.o2c.production;

import jakarta.validation.constraints.NotBlank;
import java.time.LocalDate;

/** 商品の、更新できる項目。 */
public record ProductPatch(
    @NotBlank String displayName, LocalDate lastSellDate, LocalDate discontinuedDate) {}
