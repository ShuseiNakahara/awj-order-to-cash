package com.awj.o2c.person;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(schema = "person")
public class Person extends BusinessEntity {
  @Enumerated(EnumType.STRING)
  private PersonType personType;

  private String lastName;
  private String firstName;

  @OneToMany(mappedBy = "person", cascade = CascadeType.PERSIST)
  @OrderBy("emailAddress")
  private List<EmailAddress> emailAddresses = new ArrayList<>();

  @OneToMany(mappedBy = "person", cascade = CascadeType.PERSIST)
  @OrderBy("phoneNumber")
  private List<PersonPhone> phones = new ArrayList<>();

  protected Person() {}

  public Person(PersonType personType, String lastName, String firstName) {
    this.personType = personType;
    this.lastName = lastName;
    this.firstName = firstName;
  }

  public void addEmailAddress(String emailAddress) {
    emailAddresses.add(new EmailAddress(this, emailAddress));
  }

  public void addPhone(String phoneNumber, PhoneNumberType type) {
    phones.add(new PersonPhone(this, phoneNumber, type));
  }

  public String getLastName() {
    return lastName;
  }

  public String getFirstName() {
    return firstName;
  }

  /** 最初のメールアドレス。ない場合は null を返す。 */
  public String getEmailAddress() {
    return emailAddresses.stream().map(EmailAddress::getEmailAddress).findFirst().orElse(null);
  }

  /** 最初の電話番号。ない場合は null を返す。 */
  public String getPhoneNumber() {
    return phones.stream().map(PersonPhone::getPhoneNumber).findFirst().orElse(null);
  }

  public PersonType getPersonType() {
    return personType;
  }
}
