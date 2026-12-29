package com.awj.o2c.sales;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface CurrencyRateRepository
    extends JpaRepository<CurrencyRate, Long>, JpaSpecificationExecutor<CurrencyRate> {
  Optional<CurrencyRate> findByCurrencyRateDateAndFromCurrencyAndToCurrency(
      LocalDate currencyRateDate, Currency fromCurrency, Currency toCurrency);

  /** 指定日以前で最新の換算レート。 */
  Optional<CurrencyRate>
      findFirstByFromCurrencyAndToCurrency_CurrencyCodeAndCurrencyRateDateLessThanEqualOrderByCurrencyRateDateDesc(
          Currency fromCurrency, String toCurrencyCode, LocalDate date);
}
