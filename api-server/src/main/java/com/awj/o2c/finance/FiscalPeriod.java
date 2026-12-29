package com.awj.o2c.finance;

import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.BusinessCalendar;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@IdClass(FiscalPeriod.Key.class)
@Table(schema = "finance")
public class FiscalPeriod extends AggregateRoot {
  public record Key(int fiscalYear, int fiscalPeriod) {}

  @Id private int fiscalYear;
  @Id private int fiscalPeriod;
  private LocalDate startDate;
  private LocalDate endDate;

  @Enumerated(EnumType.STRING)
  private FiscalPeriodStatus status;

  private Instant closedAt;

  /** 月次締め。締めた期間の日付を持つ計上は、次の未締めの期間に移す。 */
  public void close() {
    if (!isOpen()) throw ApiException.invalidState("Fiscal period is already closed");
    status = FiscalPeriodStatus.CLOSED;
    closedAt = BusinessCalendar.now();
    raise(new FiscalPeriodClosed(this));
  }

  /** 会計年度と期間の番号 (例: fy2026-p01)。 */
  public String getCode() {
    return "fy%04d-p%02d".formatted(fiscalYear, fiscalPeriod);
  }

  public boolean isOpen() {
    return status == FiscalPeriodStatus.OPEN;
  }

  public int getFiscalYear() {
    return fiscalYear;
  }

  public int getFiscalPeriod() {
    return fiscalPeriod;
  }

  public LocalDate getStartDate() {
    return startDate;
  }

  public LocalDate getEndDate() {
    return endDate;
  }

  public FiscalPeriodStatus getStatus() {
    return status;
  }

  public Instant getClosedAt() {
    return closedAt;
  }
}
