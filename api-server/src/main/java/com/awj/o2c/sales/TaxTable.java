package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 消費税率の表。件数が少ないため、すべて読み込んで使用する。 */
public record TaxTable(List<SalesTaxRate> rates) {
  public BigDecimal rateOn(TaxCategory category, LocalDate date) {
    return rates.stream()
        .filter(r -> r.applies(category, date))
        .map(SalesTaxRate::getTaxRate)
        .findFirst()
        .orElseThrow(() ->
            ApiException.unprocessable("tax-rate", "No " + category + " tax rate on " + date));
  }
}
