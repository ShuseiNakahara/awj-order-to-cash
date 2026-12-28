package com.awj.o2c.person;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(schema = "person", name = "address")
public class AddressEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "address_id")
  Long id;

  String addressCode;
  String addressName;
  String addressLine1;
  String addressLine2;
  String city;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "state_province_id")
  StateProvinceEntity stateProvince;

  String postalCode;

  protected AddressEntity() {}

  public AddressEntity(
      String addressCode,
      String addressName,
      String postalCode,
      StateProvinceEntity stateProvince,
      String city,
      String addressLine1,
      String addressLine2) {
    this.addressCode = addressCode;
    this.addressName = addressName;
    this.postalCode = postalCode;
    this.stateProvince = stateProvince;
    this.city = city;
    this.addressLine1 = addressLine1;
    this.addressLine2 = addressLine2;
  }

  public String addressCode() {
    return addressCode;
  }

  public String addressName() {
    return addressName;
  }

  public String addressLine1() {
    return addressLine1;
  }

  public String addressLine2() {
    return addressLine2;
  }

  public String city() {
    return city;
  }

  public StateProvinceEntity stateProvince() {
    return stateProvince;
  }

  public String postalCode() {
    return postalCode;
  }
}
