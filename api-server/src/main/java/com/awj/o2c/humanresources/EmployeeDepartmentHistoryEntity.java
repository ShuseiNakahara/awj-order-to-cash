package com.awj.o2c.humanresources;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;

@Entity
@IdClass(EmployeeDepartmentHistoryEntity.Key.class)
@Table(schema = "human_resources", name = "employee_department_history")
public class EmployeeDepartmentHistoryEntity extends AuditedEntity {
  public record Key(Long employee, Long department, LocalDate startDate) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  EmployeeEntity employee;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "department_id")
  DepartmentEntity department;

  @Id LocalDate startDate;
  LocalDate endDate;
}
