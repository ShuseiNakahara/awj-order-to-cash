package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.person.BusinessEntityEntity;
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
@Table(schema = "sales", name = "store")
public class StoreEntity extends AuditedEntity {

  @Id
  @Column(name = "business_entity_id")
  Long id;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  BusinessEntityEntity businessEntity;

  String name;
  String nameKana;
  String corporateNumber;
  String customerSegment;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_person_id")
  SalesPersonEntity salesPerson;

  public Long getId() {
    return id;
  }

  public SalesPersonEntity salesPerson() {
    return salesPerson;
  }

  public String name() {
    return name;
  }

  public String nameKana() {
    return nameKana;
  }

  public String corporateNumber() {
    return corporateNumber;
  }

  public String customerSegment() {
    return customerSegment;
  }
}
