package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.humanresources.EmployeeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(schema = "sales", name = "sales_person")
public class SalesPersonEntity extends AuditedEntity {

  @Id
  @Column(name = "business_entity_id")
  Long id;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  EmployeeEntity employee;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "territory_id")
  SalesTerritoryEntity territory;

  public Long getId() {
    return id;
  }

  public EmployeeEntity employee() {
    return employee;
  }
}
