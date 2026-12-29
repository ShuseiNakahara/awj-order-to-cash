package com.awj.o2c.receivables;

import com.awj.o2c.common.DomainEvent;
import com.awj.o2c.common.ResourceType;
import java.time.LocalDate;
import java.util.List;

interface ReceiptEvent extends DomainEvent {
  Receipt receipt();

  @Override
  default String aggregateType() {
    return "Receipt";
  }

  @Override
  default String aggregateId() {
    return receipt().getReceiptNumber();
  }

  @Override
  default Object payload() {
    return ReceiptResponse.of(receipt());
  }

  record ReceiptRegistered(Receipt receipt) implements ReceiptEvent {
    @Override
    public LocalDate businessDate() {
      return receipt.getReceiptDate();
    }
  }

  record ReceiptIdentified(Receipt receipt) implements ReceiptEvent {
    @Override
    public LocalDate businessDate() {
      return null;
    }
  }

  /**
   * 入金を消し込んだ。内容には、追加した消込だけを含める。
   *
   * @param added 追加した消込
   */
  record ReceiptApplied(Receipt receipt, List<ReceiptApplication> added) implements ReceiptEvent {
    @Override
    public LocalDate businessDate() {
      return added.getFirst().getAppliedDate();
    }

    @Override
    public Object payload() {
      return DomainEvent.fields(
          "receipt",
          ResourceType.RECEIPT.nameOf(receipt.getReceiptNumber()),
          "customer",
          ResourceType.CUSTOMER.nameOf(receipt.getCustomer().getAccountNumber()),
          "state",
          receipt.getStatus(),
          "applications",
          added.stream().map(ReceiptResponse.Application::of).toList());
    }
  }
}
