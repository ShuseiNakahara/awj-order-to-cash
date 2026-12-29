package com.awj.o2c.sales;

import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DomainEvent;
import com.awj.o2c.common.ResourceType;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

interface CustomerEvent extends DomainEvent {
  Customer customer();

  @Override
  default String aggregateType() {
    return "Customer";
  }

  @Override
  default String aggregateId() {
    return customer().getAccountNumber();
  }

  record CustomerCreated(Customer customer) implements CustomerEvent {
    @Override
    public LocalDate businessDate() {
      return customer.getOnboardedOn();
    }

    @Override
    public Object payload() {
      return CustomerResponse.of(customer);
    }
  }

  /**
   * 得意先を変更した。内容には、変更した項目だけを含める。
   *
   * @param before 変更する前の値
   */
  record CustomerUpdated(Customer customer, CustomerResponse before) implements CustomerEvent {
    @Override
    public LocalDate businessDate() {
      return BusinessCalendar.today();
    }

    @Override
    public Object payload() {
      return DomainEvent.fields(
          "customer",
          ResourceType.CUSTOMER.nameOf(customer.getAccountNumber()),
          "changes",
          changes(CustomerResponse.of(customer)),
          "rowVersion",
          customer.getRowVersion());
    }

    private Map<String, Object> changes(CustomerResponse after) {
      Map<String, Object> changes = new LinkedHashMap<>();
      diff(changes, "title", before.title(), after.title());
      diff(changes, "salesTerritory", before.salesTerritory(), after.salesTerritory());
      diff(changes, "salesEmployee", before.salesEmployee(), after.salesEmployee());
      diff(changes, "priceList", before.priceList(), after.priceList());
      diff(changes, "paymentTermCode", before.paymentTermCode(), after.paymentTermCode());
      diff(changes, "creditLimit", before.creditLimit(), after.creditLimit());
      diff(changes, "creditState", before.creditState(), after.creditState());
      diff(changes, "active", before.active(), after.active());
      return changes;
    }

    private static void diff(Map<String, Object> out, String field, Object before, Object after) {
      if (!Objects.equals(before, after)) {
        out.put(field, DomainEvent.fields("from", before, "to", after));
      }
    }
  }
}
