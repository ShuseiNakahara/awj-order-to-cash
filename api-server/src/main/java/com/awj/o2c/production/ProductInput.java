package com.awj.o2c.production;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

public record ProductInput(
    @NotBlank String productNumber,
    @Pattern(regexp = "[0-9]{13}") String janCode,
    @NotBlank String name,
    @NotBlank String nameEn,
    @NotBlank String subcategoryCode,
    @Valid Model productModel,
    @Pattern(regexp = "[RMTS]") String productLine,
    @JsonProperty("class") @Pattern(regexp = "[HML]") String productClass,
    @Pattern(regexp = "[WMU]") String style,
    String color,
    String size,
    String sizeUnitMeasureCode,
    String weight,
    String weightUnitMeasureCode,
    @NotBlank String unitMeasureCode,
    @NotBlank @Pattern(regexp = "STANDARD|REDUCED") String taxCategoryCode,
    @NotBlank String listPrice,
    @NotBlank String standardCost,
    @NotNull LocalDate sellStartDate) {

  /** 最初に使用したときに作成する。同じモデルの色違いとサイズ違いで共有する。 */
  public record Model(
      @NotBlank String productModelCode, @NotBlank String name, @NotBlank String nameEn) {}
}
