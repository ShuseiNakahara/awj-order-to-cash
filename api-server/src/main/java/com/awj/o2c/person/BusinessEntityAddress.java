package com.awj.o2c.person;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@IdClass(BusinessEntityAddress.Key.class)
@Table(schema = "person")
public class BusinessEntityAddress extends AuditedEntity {
  public record Key(Long businessEntity, Long address, Long addressType) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  private BusinessEntity businessEntity;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "address_id")
  private Address address;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "address_type_id")
  private AddressType addressType;

  protected BusinessEntityAddress() {}

  BusinessEntityAddress(BusinessEntity businessEntity, Address address, AddressType addressType) {
    this.businessEntity = businessEntity;
    this.address = address;
    this.addressType = addressType;
  }

  public Address getAddress() {
    return address;
  }

  public AddressType getAddressType() {
    return addressType;
  }
}
