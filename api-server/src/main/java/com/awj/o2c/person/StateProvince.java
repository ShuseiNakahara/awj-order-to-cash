package com.awj.o2c.person;

import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.sales.SalesTerritory;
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
@Table(schema = "person")
public class StateProvince extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "state_province_id")
  private Long id;

  private String stateProvinceCode;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "country_region_code")
  private CountryRegion countryRegion;

  private String name;
  private String nameEn;
  private String areaName;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "territory_id")
  private SalesTerritory territory;

  /** テリトリーの再編。現在と同じテリトリーの場合は何もしない。 */
  public void realign(SalesTerritory newTerritory) {
    if (newTerritory.getTerritoryCode().equals(territory.getTerritoryCode())) return;
    territory = newTerritory;
    touch();
    raise(new StateProvinceRealigned(this));
  }

  /** 国コードと都道府県・州コード (例: JP-13)。 */
  public String getKey() {
    return countryRegion.getCountryRegionCode() + "-" + stateProvinceCode;
  }

  public Long getId() {
    return id;
  }

  public String getStateProvinceCode() {
    return stateProvinceCode;
  }

  public CountryRegion getCountryRegion() {
    return countryRegion;
  }

  public String getName() {
    return name;
  }

  public String getNameEn() {
    return nameEn;
  }

  public String getAreaName() {
    return areaName;
  }

  public SalesTerritory getTerritory() {
    return territory;
  }
}
