package com.awj.o2c.production;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(schema = "purchasing", name = "ship_method")
public class ShipMethodEntity extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "ship_method_id")
  Long id;

  String shipMethodCode;
  String name;

  public Long getId() {
    return id;
  }

  public String shipMethodCode() {
    return shipMethodCode;
  }
}
