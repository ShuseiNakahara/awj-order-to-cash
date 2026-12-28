package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.person.StateProvinceEntity;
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
@Table(schema = "production", name = "location")
public class LocationEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "location_id")
  Long id;

  String locationCode;
  String name;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "state_province_id")
  StateProvinceEntity stateProvince;

  public Long getId() {
    return id;
  }

  public String locationCode() {
    return locationCode;
  }
}
