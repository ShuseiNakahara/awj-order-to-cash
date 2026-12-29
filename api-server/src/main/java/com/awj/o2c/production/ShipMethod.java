package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.NaturalId;

@Entity
@Table(schema = "purchasing")
public class ShipMethod extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "ship_method_id")
  private Long id;

  @NaturalId private String shipMethodCode;
  private String name;

  public Long getId() {
    return id;
  }

  public String getShipMethodCode() {
    return shipMethodCode;
  }

  public String getName() {
    return name;
  }
}
