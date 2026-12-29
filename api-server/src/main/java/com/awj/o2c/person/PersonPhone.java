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
@IdClass(PersonPhone.Key.class)
@Table(schema = "person")
public class PersonPhone extends AuditedEntity {
  public record Key(Long person, String phoneNumber, Long phoneNumberType) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  private Person person;

  @Id private String phoneNumber;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "phone_number_type_id")
  private PhoneNumberType phoneNumberType;

  protected PersonPhone() {}

  PersonPhone(Person person, String phoneNumber, PhoneNumberType phoneNumberType) {
    this.person = person;
    this.phoneNumber = phoneNumber;
    this.phoneNumberType = phoneNumberType;
  }

  public String getPhoneNumber() {
    return phoneNumber;
  }
}
