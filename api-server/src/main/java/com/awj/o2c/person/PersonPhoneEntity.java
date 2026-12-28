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
@IdClass(PersonPhoneEntity.Key.class)
@Table(schema = "person", name = "person_phone")
public class PersonPhoneEntity extends AuditedEntity {
  public record Key(Long person, String phoneNumber, Long phoneNumberType) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  PersonEntity person;

  @Id String phoneNumber;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "phone_number_type_id")
  PhoneNumberTypeEntity phoneNumberType;

  protected PersonPhoneEntity() {}

  public PersonPhoneEntity(
      PersonEntity person, String phoneNumber, PhoneNumberTypeEntity phoneNumberType) {
    this.person = person;
    this.phoneNumber = phoneNumber;
    this.phoneNumberType = phoneNumberType;
  }

  public String phoneNumber() {
    return phoneNumber;
  }
}
