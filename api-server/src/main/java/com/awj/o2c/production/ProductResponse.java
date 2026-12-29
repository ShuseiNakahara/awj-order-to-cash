package com.awj.o2c.production;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.sales.TaxCategory;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;

public record ProductResponse(
    String productNumber,
    String janCode,
    String name,
    String nameEn,
    String categoryCode,
    String subcategoryCode,
    String productModelCode,
    String productLine,
    @JsonProperty("class") String productClass,
    String style,
    String color,
    String size,
    String sizeUnitMeasureCode,
    String weight,
    String weightUnitMeasureCode,
    String unitMeasureCode,
    TaxCategory taxCategoryCode,
    String listPrice,
    String standardCost,
    LocalDate sellStartDate,
    LocalDate sellEndDate,
    LocalDate discontinuedDate,
    @JsonUnwrapped Audit audit) {

  static ProductResponse of(Product p) {
    return new ProductResponse(
        p.getProductNumber(),
        p.getJanCode(),
        p.getName(),
        p.getNameEn(),
        p.getProductSubcategory().getProductCategory().getCategoryCode(),
        p.getProductSubcategory().getSubcategoryCode(),
        p.getProductModel() == null ? null : p.getProductModel().getProductModelCode(),
        p.getProductLine(),
        p.getProductClass(),
        p.getStyle(),
        p.getColor(),
        p.getSize(),
        UnitMeasure.codeOf(p.getSizeUnitMeasure()),
        Decimals.str(p.getWeight()),
        UnitMeasure.codeOf(p.getWeightUnitMeasure()),
        UnitMeasure.codeOf(p.getUnitMeasure()),
        p.getTaxCategory(),
        Decimals.str(p.getListPrice()),
        Decimals.str(p.getStandardCost()),
        p.getSellStartDate(),
        p.getSellEndDate(),
        p.getDiscontinuedDate(),
        Audit.of(p));
  }
}
