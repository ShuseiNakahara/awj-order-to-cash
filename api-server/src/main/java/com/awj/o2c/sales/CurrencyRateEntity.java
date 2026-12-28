package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(schema = "sales", name = "currency_rate")
public class CurrencyRateEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "currency_rate_id")
  Long id;

  LocalDate currencyRateDate;
  String fromCurrencyCode;
  String toCurrencyCode;
  BigDecimal averageRate;
  BigDecimal endOfDayRate;

  public Long getId() {
    return id;
  }

  public BigDecimal averageRate() {
    return averageRate;
  }
}
