package com.awj.o2c.sales;

import com.awj.o2c.common.Money;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 得意先の、更新できる項目。 */
public record CustomerPatch(
    @NotBlank String title,
    @NotBlank String salesTerritory,
    String salesEmployee,
    @NotBlank String priceList,
    @NotBlank String paymentTermCode,
    @NotNull Money creditLimit,
    @NotNull Boolean active) {

  boolean changesCredit(CustomerResponse current) {
    return !creditLimit.equals(current.creditLimit());
  }

  /** 与信限度額を除く項目が変わる場合に true を返す。 */
  boolean changesTerms(CustomerResponse current) {
    return !equals(
        new CustomerPatch(
            current.title(),
            current.salesTerritory(),
            current.salesEmployee(),
            current.priceList(),
            current.paymentTermCode(),
            creditLimit,
            current.active()));
  }
}
