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
@IdClass(BusinessEntityContactEntity.Key.class)
@Table(schema = "person", name = "business_entity_contact")
public class BusinessEntityContactEntity extends AuditedEntity {
  public record Key(Long businessEntity, Long person, Long contactType) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  BusinessEntityEntity businessEntity;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "person_id")
  PersonEntity person;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "contact_type_id")
  ContactTypeEntity contactType;

  protected BusinessEntityContactEntity() {}

  public BusinessEntityContactEntity(
      BusinessEntityEntity businessEntity, PersonEntity person, ContactTypeEntity contactType) {
    this.businessEntity = businessEntity;
    this.person = person;
    this.contactType = contactType;
  }

  public BusinessEntityEntity businessEntity() {
    return businessEntity;
  }

  public PersonEntity person() {
    return person;
  }

  public ContactTypeEntity contactType() {
    return contactType;
  }
}
