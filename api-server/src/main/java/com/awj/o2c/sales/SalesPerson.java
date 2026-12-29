package com.awj.o2c.sales;

import com.awj.o2c.humanresources.Employee;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(schema = "sales")
public class SalesPerson extends Employee {
  /** 現在のテリトリー。 */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "territory_id")
  private SalesTerritory territory;

  public SalesTerritory getTerritory() {
    return territory;
  }
}
