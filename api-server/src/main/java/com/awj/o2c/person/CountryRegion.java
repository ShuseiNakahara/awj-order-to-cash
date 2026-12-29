package com.awj.o2c.person;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(schema = "person")
public class CountryRegion extends AuditedEntity {
  @Id private String countryRegionCode;

  public String getCountryRegionCode() {
    return countryRegionCode;
  }
}
