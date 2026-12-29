package com.awj.o2c.sales;

import com.awj.o2c.common.Decimals;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

/** 伝票の合計。取引通貨で表す。 */
@Embeddable
public record DocumentTotals(BigDecimal subTotal, BigDecimal taxAmt, BigDecimal totalDue) {
  public static DocumentTotals of(BigDecimal subTotal, BigDecimal taxAmt) {
    return new DocumentTotals(
        Decimals.amount(subTotal), Decimals.amount(taxAmt), Decimals.amount(subTotal.add(taxAmt)));
  }
}
