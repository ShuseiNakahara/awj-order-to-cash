package com.awj.o2c.sales;

import com.awj.o2c.common.EnumNames;
import com.awj.o2c.person.BusinessEntityContact;
import com.awj.o2c.person.Person;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CustomerContact(
    @NotNull @Pattern(regexp = "ACCOUNTING_MANAGER|ORDER_ADMINISTRATOR|OWNER|PURCHASING_MANAGER")
        String contactType,
    @NotBlank String familyName,
    @NotBlank String givenName,
    String emailAddress,
    String phoneNumber) {

  static CustomerContact of(BusinessEntityContact c) {
    Person p = c.getPerson();
    return new CustomerContact(
        EnumNames.toApi(c.getContactType().getName()),
        p.getLastName(),
        p.getFirstName(),
        p.getEmailAddress(),
        p.getPhoneNumber());
  }
}
