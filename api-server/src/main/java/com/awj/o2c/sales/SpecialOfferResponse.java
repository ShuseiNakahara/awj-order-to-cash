package com.awj.o2c.sales;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.production.Product;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record SpecialOfferResponse(
    String specialOfferCode,
    String description,
    String discountPct,
    String type,
    String category,
    LocalDate startDate,
    LocalDate endDate,
    int minQty,
    Integer maxQty,
    List<String> productNumbers,
    @JsonUnwrapped Audit audit) {

  static SpecialOfferResponse of(SpecialOffer o) {
    return new SpecialOfferResponse(
        o.getSpecialOfferCode(),
        o.getDescription(),
        Decimals.str(o.getDiscountPct()),
        o.getType(),
        o.getCategory(),
        o.getStartDate(),
        o.getEndDate(),
        o.getMinQty(),
        o.getMaxQty(),
        o.getProducts().stream().map(Product::getProductNumber).sorted().toList(),
        Audit.of(o));
  }
}
