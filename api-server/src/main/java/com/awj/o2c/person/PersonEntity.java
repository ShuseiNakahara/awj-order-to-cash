package com.awj.o2c.person;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(schema = "person", name = "person")
public class PersonEntity extends AuditedEntity {

  @Id
  @Column(name = "business_entity_id")
  Long id;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  BusinessEntityEntity businessEntity;

  String personType;
  String lastName;
  String firstName;

  @OneToMany(mappedBy = "person")
  @OrderBy("emailAddress")
  List<EmailAddressEntity> emailAddresses = new ArrayList<>();

  @OneToMany(mappedBy = "person")
  @OrderBy("phoneNumber")
  List<PersonPhoneEntity> phones = new ArrayList<>();

  protected PersonEntity() {}

  /** 店舗の連絡先 (person_type = SC)。 */
  public PersonEntity(BusinessEntityEntity businessEntity, String lastName, String firstName) {
    this.businessEntity = businessEntity;
    this.personType = "SC";
    this.lastName = lastName;
    this.firstName = firstName;
  }

  public Long getId() {
    return id;
  }

  public String lastName() {
    return lastName;
  }

  public String firstName() {
    return firstName;
  }

  public List<EmailAddressEntity> emailAddresses() {
    return emailAddresses;
  }

  public List<PersonPhoneEntity> phones() {
    return phones;
  }
}
