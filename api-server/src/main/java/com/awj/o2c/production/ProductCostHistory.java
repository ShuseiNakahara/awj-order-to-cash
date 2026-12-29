package com.awj.o2c.production;

import com.awj.o2c.common.EffectivePeriod;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 標準原価の履歴。 */
@Entity
@IdClass(ProductCostHistory.Key.class)
@Table(schema = "production")
public class ProductCostHistory extends EffectivePeriod {
  public record Key(Long product, LocalDate startDate) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  private Product product;

  private BigDecimal standardCost;

  protected ProductCostHistory() {}

  ProductCostHistory(Product product, LocalDate startDate) {
    super(startDate);
    this.product = product;
  }

  @Override
  protected void setValue(BigDecimal value) {
    standardCost = value;
  }

  BigDecimal getStandardCost() {
    return standardCost;
  }
}
