package com.awj.o2c.finance;

import com.awj.o2c.common.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@IdClass(FiscalPeriodEntity.Key.class)
@Table(schema = "finance", name = "fiscal_period")
public class FiscalPeriodEntity extends AuditedEntity {
  public record Key(Integer fiscalYear, Integer fiscalPeriod) {}

  @Id Integer fiscalYear;
  @Id Integer fiscalPeriod;
  LocalDate startDate;
  LocalDate endDate;
  String status;
  OffsetDateTime closedAt;

  public boolean isOpen() {
    return status.equals("OPEN");
  }
}
