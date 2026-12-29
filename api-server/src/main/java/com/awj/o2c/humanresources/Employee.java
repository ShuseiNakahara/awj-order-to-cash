package com.awj.o2c.humanresources;

import com.awj.o2c.person.Person;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Entity
@Table(schema = "human_resources")
public class Employee extends Person {
  private String employeeNumber;

  /** IdP の利用者の subject。IdP と対応付けるまでは null である。 */
  private String loginId;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "manager_id")
  private Employee manager;

  private String jobTitle;
  private LocalDate hireDate;
  private boolean currentFlag;

  @OneToMany(mappedBy = "employee")
  @OrderBy("startDate")
  private List<EmployeeDepartmentHistory> departmentHistory = new ArrayList<>();

  /** 指定日に所属する部門。 */
  public Optional<Department> departmentOn(LocalDate date) {
    return departmentHistory.stream()
        .filter(h -> h.covers(date))
        .reduce((earlier, later) -> later)
        .map(EmployeeDepartmentHistory::getDepartment);
  }

  public String getEmployeeNumber() {
    return employeeNumber;
  }

  public Employee getManager() {
    return manager;
  }

  public String getJobTitle() {
    return jobTitle;
  }

  public LocalDate getHireDate() {
    return hireDate;
  }

  public boolean isCurrent() {
    return currentFlag;
  }

  public String getLoginId() {
    return loginId;
  }
}
