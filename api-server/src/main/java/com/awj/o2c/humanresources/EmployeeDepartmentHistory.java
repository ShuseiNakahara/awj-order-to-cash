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
@IdClass(EmployeeDepartmentHistory.Key.class)
@Table(schema = "human_resources")
public class EmployeeDepartmentHistory extends AuditedEntity {
  public record Key(Long employee, Long department, LocalDate startDate) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  private Employee employee;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "department_id")
  private Department department;

  @Id private LocalDate startDate;
  private LocalDate endDate;

  boolean covers(LocalDate date) {
    return !startDate.isAfter(date) && (endDate == null || !endDate.isBefore(date));
  }

  public Department getDepartment() {
    return department;
  }
}
