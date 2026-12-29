package com.awj.o2c.sales;

import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;
import java.util.List;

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

  record SpecialOfferProductsAdded(SpecialOffer specialOffer, List<String> productNumbers)
      implements SpecialOfferEvent {
    @Override
    public LocalDate businessDate() {
      return BusinessCalendar.today();
    }

    @Override
    public Object payload() {
      return DomainEvent.fields(
          "specialOfferCode", specialOffer.getSpecialOfferCode(), "productNumbers", productNumbers);
    }
  }
}
