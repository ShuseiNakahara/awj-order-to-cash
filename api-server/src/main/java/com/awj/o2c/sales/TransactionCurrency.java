package com.awj.o2c.sales;

import jakarta.persistence.Embeddable;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.math.BigDecimal;

/**
 * 伝票の通貨と、伝票の日付で確定した対 JPY の換算レート。後からレートを訂正しても、伝票の値は変わらない。
 *
 * @param currencyRate 換算に使用したレート。JPY の伝票では null
 */
@Embeddable
public record TransactionCurrency(
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "currency_code") Currency currency,
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "currency_rate_id")
        CurrencyRate currencyRate,
    BigDecimal exchangeRateToJpy) {

  public BigDecimal toJpy(BigDecimal amount) {
    return amount.multiply(exchangeRateToJpy);
  }
}
