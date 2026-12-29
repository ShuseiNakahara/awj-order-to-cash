package com.awj.o2c.sales;

import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
import java.time.LocalDate;

public record PriceResponse(
    String name, String product, LocalDate firstDate, LocalDate lastDate, Money unitPrice) {

  static PriceResponse of(PriceListItem i) {
    PriceList priceList = i.getPriceList();
    String productNumber = i.getProduct().getProductNumber();
    return new PriceResponse(
        ResourceType.PRICE_LIST.nameOf(priceList.getPriceListCode())
            + "/"
            + ResourceType.PRICE.nameOf(productNumber),
        ResourceType.PRODUCT.nameOf(productNumber),
        i.getStartDate(),
        i.getEndDate(),
        Money.of(i.getUnitPrice(), priceList.getCurrency().getCurrencyCode()));
  }
}
