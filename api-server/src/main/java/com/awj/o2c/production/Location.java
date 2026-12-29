package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.person.StateProvince;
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

/** 物流センター。 */
@Entity
@Table(schema = "production")
public class Location extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "location_id")
  private Long id;

  @NaturalId private String locationCode;
  private String name;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "state_province_id")
  private StateProvince stateProvince;

  public Long getId() {
    return id;
  }

  public String getLocationCode() {
    return locationCode;
  }

  public String getName() {
    return name;
  }

  public StateProvince getStateProvince() {
    return stateProvince;
  }
}
