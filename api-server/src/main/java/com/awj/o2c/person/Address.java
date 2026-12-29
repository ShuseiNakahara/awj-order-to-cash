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
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.hibernate.annotations.NaturalId;

@Entity
@Table(schema = "person")
public class Address extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "address")
  @SequenceGenerator(
      name = "address",
      schema = "person",
      sequenceName = "address_address_id_seq",
      allocationSize = 50)
  @Column(name = "address_id")
  private Long id;

  @NaturalId private String addressCode;
  private String addressName;
  private String addressLine1;
  private String addressLine2;
  private String city;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "state_province_id")
  private StateProvince stateProvince;

  private String postalCode;

  protected Address() {}

  public Address(
      String addressCode,
      String addressName,
      String postalCode,
      StateProvince stateProvince,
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

  public String getAddressCode() {
    return addressCode;
  }

  public String getAddressName() {
    return addressName;
  }

  public String getAddressLine1() {
    return addressLine1;
  }

  public String getAddressLine2() {
    return addressLine2;
  }

  public String getCity() {
    return city;
  }

  public StateProvince getStateProvince() {
    return stateProvince;
  }

  public String getPostalCode() {
    return postalCode;
  }
}
