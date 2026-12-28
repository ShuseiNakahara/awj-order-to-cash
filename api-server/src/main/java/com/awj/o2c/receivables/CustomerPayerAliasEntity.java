package com.awj.o2c.receivables;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.sales.CustomerEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@IdClass(CustomerPayerAliasEntity.Key.class)
@Table(schema = "ar", name = "customer_payer_alias")
public class CustomerPayerAliasEntity extends AuditedEntity {
  public record Key(Long customer, String payerName) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  CustomerEntity customer;

  @Id String payerName;

  public CustomerEntity customer() {
    return customer;
  }

  public String payerName() {
    return payerName;
  }
}
