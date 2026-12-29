package com.awj.o2c.sales;

import com.awj.o2c.person.BusinessEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** 得意先の企業。 */
@Entity
@Table(schema = "sales")
public class Store extends BusinessEntity {
  private String name;
  private String nameKana;

  private String corporateNumber;

  @Enumerated(EnumType.STRING)
  private CustomerSegment customerSegment;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_person_id")
  private SalesPerson salesPerson;

  protected Store() {}

  public Store(
      String name,
      String nameKana,
      String corporateNumber,
      CustomerSegment customerSegment,
      SalesPerson salesPerson) {
    this.name = name;
    this.nameKana = nameKana;
    this.corporateNumber = corporateNumber;
    this.customerSegment = customerSegment;
    this.salesPerson = salesPerson;
  }

  void setName(String name) {
    this.name = name;
  }

  void setSalesPerson(SalesPerson salesPerson) {
    this.salesPerson = salesPerson;
  }

  public String getName() {
    return name;
  }

  public String getNameKana() {
    return nameKana;
  }

  public String getCorporateNumber() {
    return corporateNumber;
  }

  public CustomerSegment getCustomerSegment() {
    return customerSegment;
  }

  public SalesPerson getSalesPerson() {
    return salesPerson;
  }
}
