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

/** 主キーは (business_entity_id, email_address_id) だが、後者だけで一意になるため、単独の識別子として扱う。 */
@Entity
@Table(schema = "person", name = "email_address")
public class EmailAddressEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "email_address_id")
  Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  PersonEntity person;

  String emailAddress;

  protected EmailAddressEntity() {}

  public EmailAddressEntity(PersonEntity person, String emailAddress) {
    this.person = person;
    this.emailAddress = emailAddress;
  }

  public String emailAddress() {
    return emailAddress;
  }
}
