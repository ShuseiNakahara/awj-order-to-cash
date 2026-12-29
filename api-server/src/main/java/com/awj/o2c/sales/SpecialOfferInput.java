package com.awj.o2c.sales;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

public record SpecialOfferInput(
    @NotBlank String specialOfferCode,
    @NotBlank String description,
    @NotBlank String discountPct,
    @NotBlank String type,
    @NotBlank String category,
    @NotNull LocalDate startDate,
    @NotNull LocalDate endDate,
    @Min(0) Integer minQty,
    @Min(0) Integer maxQty,
    @NotEmpty List<@NotBlank String> productNumbers) {}
