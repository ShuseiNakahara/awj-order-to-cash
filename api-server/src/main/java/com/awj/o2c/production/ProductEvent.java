package com.awj.o2c.production;

import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;

/** 商品のイベント。内容は商品の表現と同じである。 */
interface ProductEvent extends DomainEvent {
  Product product();

  @Override
  default String aggregateType() {
    return "Product";
  }

  @Override
  default String aggregateId() {
    return product().getProductNumber();
  }

  @Override
  default Object payload() {
    return ProductResponse.of(product());
  }

  record ProductCreated(Product product) implements ProductEvent {
    @Override
    public LocalDate businessDate() {
      return product.getSellStartDate();
    }
  }

  record ProductUpdated(Product product) implements ProductEvent {
    @Override
    public LocalDate businessDate() {
      return BusinessCalendar.today();
    }
  }
}
