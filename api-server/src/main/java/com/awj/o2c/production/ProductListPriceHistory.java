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

/** 希望小売価格の履歴。 */
@Entity
@IdClass(ProductListPriceHistory.Key.class)
@Table(schema = "production")
public class ProductListPriceHistory extends EffectivePeriod {
  public record Key(Long product, LocalDate startDate) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  private Product product;

  private BigDecimal listPrice;

  protected ProductListPriceHistory() {}

  ProductListPriceHistory(Product product, LocalDate startDate) {
    super(startDate);
    this.product = product;
  }

  @Override
  protected void setValue(BigDecimal value) {
    listPrice = value;
  }

  BigDecimal getListPrice() {
    return listPrice;
  }
}
