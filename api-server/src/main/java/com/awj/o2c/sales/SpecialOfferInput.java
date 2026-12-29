package com.awj.o2c.sales;

import com.awj.o2c.common.Decimal;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record SpecialOfferInput(
    @NotBlank String description,
    @NotNull Decimal discountRate,
    @NotBlank String offerType,
    @NotBlank String category,
    @NotNull LocalDate firstDate,
    @NotNull LocalDate lastDate,
    @Min(0) Integer minQuantity,
    @Min(0) Integer maxQuantity,
    @NotNull @Size(max = 1000) List<@NotBlank String> products) {}
