package com.awj.o2c.billing;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicInsert;

@Entity
@DynamicInsert
@Table(schema = "billing", name = "billing_run")
public class BillingRunEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "billing_run_id")
  Long id;

  String runNumber;
  LocalDate closingDate;
  int closingDay;
  String status;
  Integer invoiceCount;
  OffsetDateTime startedAt;
  OffsetDateTime completedAt;

  public String runNumber() {
    return runNumber;
  }
}
