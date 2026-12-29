package com.awj.o2c.sales;

import com.awj.o2c.common.DomainEvent;
import com.awj.o2c.common.Money;
import com.awj.o2c.common.ResourceType;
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
          "salesOrder",
          ResourceType.SALES_ORDER.nameOf(aggregateId()),
          "customer",
          ResourceType.CUSTOMER.nameOf(order.getCustomer().getAccountNumber()),
          "orderAmount",
          Money.yen(orderAmountJpy));
    }
  }

  record SalesOrderCreditHeld(SalesOrder order, BigDecimal exposureJpy, BigDecimal orderAmountJpy)
      implements SalesOrderEvent {
    @Override
    public Object payload() {
      return DomainEvent.fields(
          "salesOrder",
          ResourceType.SALES_ORDER.nameOf(aggregateId()),
          "customer",
          ResourceType.CUSTOMER.nameOf(order.getCustomer().getAccountNumber()),
          "creditLimit",
          Money.yen(order.getCustomer().getCreditLimitJpy()),
          "creditState",
          order.getCustomer().getCreditStatus(),
          "exposure",
          Money.yen(exposureJpy),
          "orderAmount",
          Money.yen(orderAmountJpy));
    }
  }

  record SalesOrderCreditReleased(SalesOrder order) implements SalesOrderEvent {
    @Override
    public Object payload() {
      return DomainEvent.fields(
          "salesOrder",
          ResourceType.SALES_ORDER.nameOf(aggregateId()),
          "customer",
          ResourceType.CUSTOMER.nameOf(order.getCustomer().getAccountNumber()));
    }
  }

  record SalesOrderCancelled(SalesOrder order) implements SalesOrderEvent {
    @Override
    public Object payload() {
      return DomainEvent.fields(
          "salesOrder",
          ResourceType.SALES_ORDER.nameOf(aggregateId()),
          "customer",
          ResourceType.CUSTOMER.nameOf(order.getCustomer().getAccountNumber()),
          "reasonCode",
          order.getCancelReason());
    }
  }
}
