package com.awj.o2c.production;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.sales.TaxCategory;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;

public record ProductResponse(
    String name,
    String janCode,
    String displayName,
    String displayNameEn,
    String categoryCode,
    String subcategoryCode,
    Model productModel,
    String productLine,
    String productClass,
    String style,
    String color,
    String size,
    String sizeUnitMeasureCode,
    Decimal weight,
    String weightUnitMeasureCode,
    String unitMeasureCode,
    TaxCategory taxCategoryCode,
    Money listPrice,
    Money standardCost,
    LocalDate firstSellDate,
    LocalDate lastSellDate,
    LocalDate discontinuedDate,
    @JsonUnwrapped Audit audit) {

  public record Model(String productModelCode, String displayName, String displayNameEn) {
    static Model of(ProductModel m) {
      return m == null ? null : new Model(m.getProductModelCode(), m.getName(), m.getNameEn());
    }
  }

  static ProductResponse of(Product p) {
    return new ProductResponse(
        ResourceType.PRODUCT.nameOf(p.getProductNumber()),
        p.getJanCode(),
        p.getName(),
        p.getNameEn(),
        p.getProductSubcategory().getProductCategory().getCategoryCode(),
        p.getProductSubcategory().getSubcategoryCode(),
        Model.of(p.getProductModel()),
        p.getProductLine(),
        p.getProductClass(),
        p.getStyle(),
        p.getColor(),
        p.getSize(),
        UnitMeasure.codeOf(p.getSizeUnitMeasure()),
        Decimal.of(p.getWeight()),
        UnitMeasure.codeOf(p.getWeightUnitMeasure()),
        UnitMeasure.codeOf(p.getUnitMeasure()),
        p.getTaxCategory(),
        Money.yen(p.getListPrice()),
        Money.yen(p.getStandardCost()),
        p.getSellStartDate(),
        p.getSellEndDate(),
        p.getDiscontinuedDate(),
        Audit.of(p));
  }
}
