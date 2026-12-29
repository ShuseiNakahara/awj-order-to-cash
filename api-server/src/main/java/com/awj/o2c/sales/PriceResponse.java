package com.awj.o2c.sales;

import com.awj.o2c.common.Decimals;
import java.time.LocalDate;

public record PriceResponse(
    String productNumber,
    LocalDate startDate,
    LocalDate endDate,
    String unitPrice,
    String currencyCode) {

  static PriceResponse of(PriceListItem i) {
    return new PriceResponse(
        i.getProduct().getProductNumber(),
        i.getStartDate(),
        i.getEndDate(),
        Decimals.str(i.getUnitPrice()),
        i.getPriceList().getCurrency().getCurrencyCode());
  }
}
