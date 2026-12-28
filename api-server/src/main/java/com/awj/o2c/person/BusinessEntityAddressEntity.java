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
@IdClass(BusinessEntityAddressEntity.Key.class)
@Table(schema = "person", name = "business_entity_address")
public class BusinessEntityAddressEntity extends AuditedEntity {
  public record Key(Long businessEntity, Long address, Long addressType) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  BusinessEntityEntity businessEntity;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "address_id")
  AddressEntity address;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "address_type_id")
  AddressTypeEntity addressType;

  protected BusinessEntityAddressEntity() {}

  public BusinessEntityAddressEntity(
      BusinessEntityEntity businessEntity, AddressEntity address, AddressTypeEntity addressType) {
    this.businessEntity = businessEntity;
    this.address = address;
    this.addressType = addressType;
  }

  public BusinessEntityEntity businessEntity() {
    return businessEntity;
  }

  public AddressEntity address() {
    return address;
  }

  public AddressTypeEntity addressType() {
    return addressType;
  }
}
