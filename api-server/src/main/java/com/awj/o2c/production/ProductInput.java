package com.awj.o2c.production;

import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

public record ProductInput(
    @Pattern(regexp = "[0-9]{13}") String janCode,
    @NotBlank String displayName,
    @NotBlank String displayNameEn,
    @NotBlank String subcategoryCode,
    @Valid Model productModel,
    @Pattern(regexp = "[RMTS]") String productLine,
    @Pattern(regexp = "[HML]") String productClass,
    @Pattern(regexp = "[WMU]") String style,
    String color,
    String size,
    String sizeUnitMeasureCode,
    Decimal weight,
    String weightUnitMeasureCode,
    @NotBlank String unitMeasureCode,
    @NotBlank @Pattern(regexp = "STANDARD|REDUCED") String taxCategoryCode,
    @NotNull Money listPrice,
    @NotNull Money standardCost,
    @NotNull LocalDate firstSellDate,
    LocalDate lastSellDate,
    LocalDate discontinuedDate) {

  /** 最初に使用したときに作成する。同じモデルの色違いとサイズ違いで共有する。 */
  public record Model(
      @NotBlank String productModelCode,
      @NotBlank String displayName,
      @NotBlank String displayNameEn) {}
}
