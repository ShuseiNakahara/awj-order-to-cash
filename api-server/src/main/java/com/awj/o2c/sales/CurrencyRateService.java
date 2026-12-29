package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CurrencyRateService {
  private static final Filter<CurrencyRate> FILTER =
      new Filter<CurrencyRate>()
          .equal("baseCurrencyCode", "fromCurrency.currencyCode", v -> v)
          .compare("currencyRateDate", "currencyRateDate", LocalDate::parse);

  private final CurrencyRateRepository rates;
  private final References references;

  public CurrencyRateService(CurrencyRateRepository rates, References references) {
    this.rates = rates;
    this.references = references;
  }

  public Page<CurrencyRateResponse> list(PageRequest page) {
    return rates.findPageByKey(
        ResourceType.CURRENCY_RATE,
        FILTER.parse(page.filter()),
        page,
        "id",
        CurrencyRate::getId,
        Long::valueOf,
        CurrencyRateResponse::of);
  }

  public CurrencyRateResponse get(String id) {
    return CurrencyRateId.parse(id)
        .flatMap(this::find)
        .map(CurrencyRateResponse::of)
        .orElseThrow(() -> ApiException.notFound("Currency rate", id));
  }

  private Optional<CurrencyRate> find(CurrencyRateId id) {
    return rates.findByCurrencyRateDateAndFromCurrency_CurrencyCodeAndToCurrency_CurrencyCode(
        id.date(), id.baseCurrencyCode(), Currency.JPY);
  }

  @Transactional
  public List<CurrencyRateResponse> batchUpdate(CurrencyRateBatch batch) {
    List<CurrencyRate> updated = new ArrayList<>();
    for (CurrencyRateBatch.Update request : batch.requests()) {
      CurrencyRateBatch.Rate in = request.currencyRate();
      CurrencyRateId id =
          CurrencyRateId.parse(ResourceType.CURRENCY_RATE.idOf(in.name(), "currencyRate.name"))
              .orElseThrow(() ->
                  ApiException.badRequest(
                      "currencyRate.name must be like 'currencyRates/usd-jpy-2026-04-01'"));
      CurrencyRate rate =
          find(id)
              .orElseGet(() -> {
                if (!Boolean.TRUE.equals(batch.allowMissing())) {
                  throw ApiException.notFound("Currency rate", id.toString());
                }
                return new CurrencyRate(
                    id.date(), currency(id.baseCurrencyCode()), currency(Currency.JPY));
              });
      rate.setRates(
          Decimals.required("averageRate", in.averageRate()),
          Decimals.required("endOfDayRate", in.endOfDayRate()));
      updated.add(rates.save(rate));
    }
    rates.flush();
    return updated.stream().map(CurrencyRateResponse::of).toList();
  }

  private Currency currency(String code) {
    return references.byCode(Currency.class, code, "currencyRate.name");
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
