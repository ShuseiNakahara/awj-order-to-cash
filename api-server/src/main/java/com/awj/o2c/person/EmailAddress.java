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

/** 主キーは AdventureWorks と同じ (business_entity_id, email_address_id) だが、後者だけで一意になるため、単独の識別子として扱う。 */
@Entity
@Table(schema = "person")
public class EmailAddress extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "email_address")
  @SequenceGenerator(
      name = "email_address",
      schema = "person",
      sequenceName = "email_address_email_address_id_seq",
      allocationSize = 50)
  @Column(name = "email_address_id")
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "business_entity_id")
  private Person person;

  private String emailAddress;

  protected EmailAddress() {}

  EmailAddress(Person person, String emailAddress) {
    this.person = person;
    this.emailAddress = emailAddress;
  }

  public String getEmailAddress() {
    return emailAddress;
  }

  public Person getPerson() {
    return person;
  }
}
