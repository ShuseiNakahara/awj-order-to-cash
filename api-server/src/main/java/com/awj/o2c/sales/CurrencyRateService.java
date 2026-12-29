package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.References;
import com.awj.o2c.common.Specs;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CurrencyRateService {
  private final CurrencyRateRepository rates;
  private final References references;

  public CurrencyRateService(CurrencyRateRepository rates, References references) {
    this.rates = rates;
    this.references = references;
  }

  public List<CurrencyRateItem> list(String fromCurrencyCode, LocalDate from, LocalDate to) {
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    Specification<CurrencyRate> filter =
        Specs.<CurrencyRate>equal("fromCurrency.currencyCode", fromCurrencyCode)
            .and(Specs.atLeast("currencyRateDate", from == null ? today.minusDays(31) : from))
            .and(Specs.atMost("currencyRateDate", to == null ? today.plusDays(1) : to));
    return rates
        .findBy(
            filter,
            q ->
                q.sortBy(Sort.by("currencyRateDate", "fromCurrency.currencyCode"))
                    .limit(5000)
                    .all())
        .stream()
        .map(CurrencyRateItem::of)
        .toList();
  }

  /** 同じ日付と通貨のレートがある場合は、値を置き換える。 */
  @Transactional
  public void put(List<CurrencyRateItem> items) {
    for (CurrencyRateItem item : items) {
      Currency from = references.byCode(Currency.class, item.fromCurrencyCode(), "currencyCode");
      Currency to = references.byCode(Currency.class, item.toCurrencyCode(), "currencyCode");
      CurrencyRate rate =
          rates
              .findByCurrencyRateDateAndFromCurrencyAndToCurrency(item.currencyRateDate(), from, to)
              .orElseGet(() -> new CurrencyRate(item.currencyRateDate(), from, to));
      rate.setRates(
          Decimals.required("averageRate", item.averageRate()),
          Decimals.required("endOfDayRate", item.endOfDayRate()));
      rates.save(rate);
    }
    rates.flush();
  }

  /** 指定日の伝票に使用する通貨と換算レート。 */
  public TransactionCurrency transactionCurrency(Currency currency, LocalDate date) {
    if (currency.getCurrencyCode().equals(Currency.JPY)) {
      return new TransactionCurrency(currency, null, Decimals.exchangeRate(BigDecimal.ONE));
    }
    return rates
        .findFirstByFromCurrencyAndToCurrency_CurrencyCodeAndCurrencyRateDateLessThanEqualOrderByCurrencyRateDateDesc(
            currency, Currency.JPY, date)
        .map(r -> new TransactionCurrency(currency, r, r.getAverageRate()))
        .orElseThrow(() ->
            ApiException.unprocessable(
                "currency-rate", "No currency rate for " + currency.getCurrencyCode()));
  }
}
