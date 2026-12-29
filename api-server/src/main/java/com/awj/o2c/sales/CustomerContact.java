package com.awj.o2c.sales;

import com.awj.o2c.person.BusinessEntityContact;
import com.awj.o2c.person.Person;
import jakarta.validation.constraints.NotBlank;

public record CustomerContact(
    @NotBlank String contactType,
    @NotBlank String lastName,
    @NotBlank String firstName,
    String emailAddress,
    String phoneNumber) {

  static CustomerContact of(BusinessEntityContact c) {
    Person p = c.getPerson();
    return new CustomerContact(
        c.getContactType().getName(),
        p.getLastName(),
        p.getFirstName(),
        p.getEmailAddress(),
        p.getPhoneNumber());
  }
}
