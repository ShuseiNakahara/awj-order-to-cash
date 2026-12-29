package com.awj.o2c.fulfillment;

import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;

/** 返品のイベント。内容は返品の表現と同じである。 */
interface SalesReturnEvent extends DomainEvent {
  SalesReturn salesReturn();

  @Override
  default String aggregateType() {
    return "SalesReturn";
  }

  @Override
  default String aggregateId() {
    return salesReturn().getReturnNumber();
  }

  @Override
  default Object payload() {
    return SalesReturnResponse.of(salesReturn());
  }

  record SalesReturnRequested(SalesReturn salesReturn) implements SalesReturnEvent {
    @Override
    public LocalDate businessDate() {
      return salesReturn.getRequestedDate();
    }
  }

  record SalesReturnReceived(SalesReturn salesReturn) implements SalesReturnEvent {
    @Override
    public LocalDate businessDate() {
      return salesReturn.getReceivedDate();
    }
  }

  record SalesReturnRejected(SalesReturn salesReturn) implements SalesReturnEvent {
    @Override
    public LocalDate businessDate() {
      return null;
    }
  }
}
