package com.awj.o2c.sales;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.production.Product;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record SpecialOfferResponse(
    String name,
    String description,
    Decimal discountRate,
    String offerType,
    String category,
    LocalDate firstDate,
    LocalDate lastDate,
    int minQuantity,
    Integer maxQuantity,
    List<String> products,
    @JsonUnwrapped Audit audit) {

  static SpecialOfferResponse of(SpecialOffer o) {
    return new SpecialOfferResponse(
        ResourceType.SPECIAL_OFFER.nameOf(o.getSpecialOfferCode()),
        o.getDescription(),
        Decimal.of(o.getDiscountPct()),
        o.getType(),
        o.getCategory(),
        o.getStartDate(),
        o.getEndDate(),
        o.getMinQty(),
        o.getMaxQty(),
        o.getProducts().stream()
            .map(Product::getProductNumber)
            .sorted()
            .map(ResourceType.PRODUCT::nameOf)
            .toList(),
        Audit.of(o));
  }
}
