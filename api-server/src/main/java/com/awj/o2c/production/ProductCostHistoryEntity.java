package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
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
@IdClass(ProductCostHistoryEntity.Key.class)
@Table(schema = "production", name = "product_cost_history")
public class ProductCostHistoryEntity extends AuditedEntity {
  public record Key(Long product, LocalDate startDate) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  ProductEntity product;

  @Id LocalDate startDate;
  LocalDate endDate;
  BigDecimal standardCost;
}
