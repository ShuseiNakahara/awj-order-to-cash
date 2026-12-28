package com.awj.o2c.finance;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(schema = "finance", name = "company")
public class CompanyEntity extends AuditedEntity {

  @Id String companyCode;
  String invoiceRegistrationNumber;
}
