package com.awj.o2c.sales;

import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.DomainEvent;
import java.math.BigDecimal;
import java.time.LocalDate;

interface SalesOrderEvent extends DomainEvent {
  SalesOrder order();

  @Override
  default String aggregateType() {
    return "SalesOrder";
  }

  @Override
  default String aggregateId() {
    return order().getSalesOrderNumber();
  }

  @Override
  default LocalDate businessDate() {
    return null;
  }

  record SalesOrderCreated(SalesOrder order) implements SalesOrderEvent {
    @Override
    public LocalDate businessDate() {
      return order.getOrderDate();
    }

    @Override
    public Object payload() {
      return SalesOrderResponse.of(order);
    }
  }

  record SalesOrderConfirmed(SalesOrder order, BigDecimal orderAmountJpy)
      implements SalesOrderEvent {
    @Override
    public Object payload() {
      return DomainEvent.fields(
          "salesOrderNumber",
          aggregateId(),
          "accountNumber",
          order.getCustomer().getAccountNumber(),
          "orderAmountJpy",
          Decimals.str(orderAmountJpy));
    }
  }

  record SalesOrderCreditHeld(SalesOrder order, BigDecimal exposureJpy, BigDecimal orderAmountJpy)
      implements SalesOrderEvent {
    @Override
    public Object payload() {
      return DomainEvent.fields(
          "salesOrderNumber",
          aggregateId(),
          "accountNumber",
          order.getCustomer().getAccountNumber(),
          "creditLimitJpy",
          Decimals.str(order.getCustomer().getCreditLimitJpy()),
          "creditStatus",
          order.getCustomer().getCreditStatus(),
          "exposureJpy",
          Decimals.str(exposureJpy),
          "orderAmountJpy",
          Decimals.str(orderAmountJpy));
    }
  }

  record SalesOrderCreditReleased(SalesOrder order) implements SalesOrderEvent {
    @Override
    public Object payload() {
      return DomainEvent.fields(
          "salesOrderNumber",
          aggregateId(),
          "accountNumber",
          order.getCustomer().getAccountNumber());
    }
  }

  record SalesOrderCancelled(SalesOrder order) implements SalesOrderEvent {
    @Override
    public Object payload() {
      return DomainEvent.fields(
          "salesOrderNumber",
          aggregateId(),
          "accountNumber",
          order.getCustomer().getAccountNumber(),
          "reasonCode",
          order.getCancelReason());
    }
  }
}
