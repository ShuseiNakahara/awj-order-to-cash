package com.awj.o2c.sales;

import com.awj.o2c.common.EffectivePeriod;
import com.awj.o2c.production.Product;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 商品の仕切価格。 */
@Entity
@IdClass(PriceListItem.Key.class)
@Table(schema = "sales")
public class PriceListItem extends EffectivePeriod {
  public record Key(Long priceList, Long product, LocalDate startDate) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "price_list_id")
  private PriceList priceList;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  private Product product;

  private BigDecimal unitPrice;

  protected PriceListItem() {}

  PriceListItem(PriceList priceList, Product product, LocalDate startDate) {
    super(startDate);
    this.priceList = priceList;
    this.product = product;
  }

  @Override
  protected void setValue(BigDecimal value) {
    unitPrice = value;
  }

  public PriceList getPriceList() {
    return priceList;
  }

  public Product getProduct() {
    return product;
  }

  public BigDecimal getUnitPrice() {
    return unitPrice;
  }
}
