package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(schema = "sales")
public class SalesTaxRate extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "sales_tax_rate_id")
  private Long id;

  @Enumerated(EnumType.STRING)
  @Column(name = "tax_category_code")
  private TaxCategory taxCategory;

  private LocalDate startDate;
  private LocalDate endDate;
  private BigDecimal taxRate;

  public Long getId() {
    return id;
  }

  boolean applies(TaxCategory category, LocalDate date) {
    return taxCategory == category
        && !startDate.isAfter(date)
        && (endDate == null || !endDate.isBefore(date));
  }

  BigDecimal getTaxRate() {
    return taxRate;
  }
}
