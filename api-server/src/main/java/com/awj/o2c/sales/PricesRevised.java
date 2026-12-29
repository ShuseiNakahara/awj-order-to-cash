package com.awj.o2c.sales;

import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;
import java.util.List;

record PricesRevised(PriceList priceList, LocalDate startDate, List<PriceListItem> items)
    implements DomainEvent {
  @Override
  public String aggregateType() {
    return "PriceList";
  }

  @Override
  public String aggregateId() {
    return priceList.getPriceListCode();
  }

  @Override
  public LocalDate businessDate() {
    return startDate;
  }

  @Override
  public Object payload() {
    return DomainEvent.fields(
        "priceListCode",
        priceList.getPriceListCode(),
        "startDate",
        startDate,
        "items",
        items.stream().map(PriceResponse::of).toList());
  }
}
