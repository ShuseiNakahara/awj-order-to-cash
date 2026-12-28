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
@Table(schema = "sales", name = "sales_tax_rate")
public class SalesTaxRateEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "sales_tax_rate_id")
  Long id;

  String taxCategoryCode;
  LocalDate startDate;
  LocalDate endDate;
  BigDecimal taxRate;
}
