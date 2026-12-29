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
@IdClass(BusinessEntityContact.Key.class)
@Table(schema = "person")
public class BusinessEntityContact extends AuditedEntity {
  public record Key(Long businessEntity, Long person, Long contactType) {}

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  private BusinessEntity businessEntity;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "person_id")
  private Person person;

  @Id
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "contact_type_id")
  private ContactType contactType;

  protected BusinessEntityContact() {}

  BusinessEntityContact(BusinessEntity businessEntity, Person person, ContactType contactType) {
    this.businessEntity = businessEntity;
    this.person = person;
    this.contactType = contactType;
  }

  public Person getPerson() {
    return person;
  }

  public ContactType getContactType() {
    return contactType;
  }
}
