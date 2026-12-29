package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.person.CountryRegion;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.NaturalId;

@Entity
@Table(schema = "sales")
public class SalesTerritory extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "territory_id")
  private Long id;

  @NaturalId private String territoryCode;
  private String name;

  /** 複数の国にまたがる場合は null になる。 */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "country_region_code")
  private CountryRegion countryRegion;

  private String groupName;

  public Long getId() {
    return id;
  }

  public String getTerritoryCode() {
    return territoryCode;
  }

  public String getName() {
    return name;
  }

  public CountryRegion getCountryRegion() {
    return countryRegion;
  }

  public String getGroupName() {
    return groupName;
  }
}
