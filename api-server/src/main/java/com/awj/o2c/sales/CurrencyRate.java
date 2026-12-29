package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.common.Decimals;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 換算レート。average_rate は TTM (仲値) であり、受注と請求書の換算に使用する。 */
@Entity
@Table(schema = "sales")
public class CurrencyRate extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "currency_rate")
  @SequenceGenerator(
      name = "currency_rate",
      schema = "sales",
      sequenceName = "currency_rate_currency_rate_id_seq",
      allocationSize = 50)
  @Column(name = "currency_rate_id")
  private Long id;

  private LocalDate currencyRateDate;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "from_currency_code")
  private Currency fromCurrency;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "to_currency_code")
  private Currency toCurrency;

  private BigDecimal averageRate;
  private BigDecimal endOfDayRate;

  protected CurrencyRate() {}

  public CurrencyRate(LocalDate currencyRateDate, Currency fromCurrency, Currency toCurrency) {
    this.currencyRateDate = currencyRateDate;
    this.fromCurrency = fromCurrency;
    this.toCurrency = toCurrency;
  }

  public void setRates(BigDecimal average, BigDecimal endOfDay) {
    averageRate = Decimals.exchangeRate(average);
    endOfDayRate = Decimals.exchangeRate(endOfDay);
  }

  public Long getId() {
    return id;
  }

  public LocalDate getCurrencyRateDate() {
    return currencyRateDate;
  }

  public Currency getFromCurrency() {
    return fromCurrency;
  }

  public Currency getToCurrency() {
    return toCurrency;
  }

  public BigDecimal getAverageRate() {
    return averageRate;
  }

  public BigDecimal getEndOfDayRate() {
    return endOfDayRate;
  }
}
