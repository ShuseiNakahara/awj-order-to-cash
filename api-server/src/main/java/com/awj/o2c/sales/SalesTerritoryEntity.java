package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(schema = "sales", name = "sales_territory")
public class SalesTerritoryEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "territory_id")
  Long id;

  String territoryCode;
  String name;
  String countryRegionCode;
  String groupName;

  public Long getId() {
    return id;
  }

  public String territoryCode() {
    return territoryCode;
  }
}
