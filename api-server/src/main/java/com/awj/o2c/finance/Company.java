package com.awj.o2c.finance;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 自社。 */
@Entity
@Table(schema = "finance")
public class Company extends AuditedEntity {
  @Id private String companyCode;
  private String invoiceRegistrationNumber;

  /** 適格請求書発行事業者の登録番号。 */
  public String getInvoiceRegistrationNumber() {
    return invoiceRegistrationNumber;
  }
}
