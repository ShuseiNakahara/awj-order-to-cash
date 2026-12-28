package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.production.ProductEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@IdClass(PriceListItemEntity.Key.class)
@Table(schema = "sales", name = "price_list_item")
public class PriceListItemEntity extends AuditedEntity {
  public record Key(Long priceList, Long product, LocalDate startDate) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "price_list_id")
  PriceListEntity priceList;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  ProductEntity product;

  @Id LocalDate startDate;
  LocalDate endDate;
  BigDecimal unitPrice;
}
