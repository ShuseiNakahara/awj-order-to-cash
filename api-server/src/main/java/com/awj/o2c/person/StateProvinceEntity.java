package com.awj.o2c.person;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.sales.SalesTerritoryEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(schema = "person", name = "state_province")
public class StateProvinceEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "state_province_id")
  Long id;

  String stateProvinceCode;
  String countryRegionCode;
  String name;
  String nameEn;
  String areaName;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "territory_id")
  SalesTerritoryEntity territory;

  public String stateProvinceCode() {
    return stateProvinceCode;
  }

  public String countryRegionCode() {
    return countryRegionCode;
  }

  public String name() {
    return name;
  }

  public String nameEn() {
    return nameEn;
  }

  public String areaName() {
    return areaName;
  }

  public SalesTerritoryEntity territory() {
    return territory;
  }
}
