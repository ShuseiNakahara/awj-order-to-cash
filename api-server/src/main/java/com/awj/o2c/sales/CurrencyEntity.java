package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(schema = "sales", name = "currency")
public class CurrencyEntity extends AuditedEntity {
  @Id String currencyCode;
}
