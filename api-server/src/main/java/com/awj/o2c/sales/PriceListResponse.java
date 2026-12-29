package com.awj.o2c.sales;

import com.awj.o2c.common.ResourceType;

public record PriceListResponse(String name, String currencyCode) {
  static PriceListResponse of(PriceList p) {
    return new PriceListResponse(
        ResourceType.PRICE_LIST.nameOf(p.getPriceListCode()), p.getCurrency().getCurrencyCode());
  }
}
