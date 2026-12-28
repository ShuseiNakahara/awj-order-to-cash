package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(schema = "sales", name = "price_list")
public class PriceListEntity extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "price_list_id")
  Long id;

  String priceListCode;
  String currencyCode;

  public Long getId() {
    return id;
  }

  public String priceListCode() {
    return priceListCode;
  }

  public String currencyCode() {
    return currencyCode;
  }
}
