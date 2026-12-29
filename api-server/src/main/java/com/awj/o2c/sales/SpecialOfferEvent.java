package com.awj.o2c.sales;

import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DomainEvent;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.production.Product;
import java.time.LocalDate;

interface SpecialOfferEvent extends DomainEvent {
  SpecialOffer specialOffer();

  @Override
  default String aggregateType() {
    return "SpecialOffer";
  }

  @Override
  default String aggregateId() {
    return specialOffer().getSpecialOfferCode();
  }

  record SpecialOfferCreated(SpecialOffer specialOffer) implements SpecialOfferEvent {
    @Override
    public LocalDate businessDate() {
      return specialOffer.getStartDate();
    }

    @Override
    public Object payload() {
      return SpecialOfferResponse.of(specialOffer);
    }
  }

  record SpecialOfferProductAdded(SpecialOffer specialOffer, Product product)
      implements SpecialOfferEvent {
    @Override
    public LocalDate businessDate() {
      return BusinessCalendar.today();
    }

    @Override
    public Object payload() {
      return DomainEvent.fields(
          "specialOffer",
          ResourceType.SPECIAL_OFFER.nameOf(specialOffer.getSpecialOfferCode()),
          "product",
          ResourceType.PRODUCT.nameOf(product.getProductNumber()));
    }
  }
}
