package com.awj.o2c.sales;

import com.awj.o2c.common.PagedRepository;
import java.time.LocalDate;
import java.util.Optional;

public interface CurrencyRateRepository extends PagedRepository<CurrencyRate, Long> {
  Optional<CurrencyRate>
      findByCurrencyRateDateAndFromCurrency_CurrencyCodeAndToCurrency_CurrencyCode(
          LocalDate currencyRateDate, String fromCurrencyCode, String toCurrencyCode);

  /** 指定日以前で最新の換算レート。 */
  Optional<CurrencyRate>
      findFirstByFromCurrencyAndToCurrency_CurrencyCodeAndCurrencyRateDateLessThanEqualOrderByCurrencyRateDateDesc(
          Currency fromCurrency, String toCurrencyCode, LocalDate date);
}
