package com.awj.o2c.humanresources;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.person.PersonEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;

@Entity
@Table(schema = "human_resources", name = "employee")
public class EmployeeEntity extends AuditedEntity {

  @Id
  @Column(name = "business_entity_id")
  Long id;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  PersonEntity person;

  String employeeNumber;
  String loginId;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "manager_id")
  EmployeeEntity manager;

  String jobTitle;
  LocalDate hireDate;
  boolean currentFlag;

  public String employeeNumber() {
    return employeeNumber;
  }
}
