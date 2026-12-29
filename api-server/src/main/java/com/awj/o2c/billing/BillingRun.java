package com.awj.o2c.billing;

import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.BusinessCalendar;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.NaturalId;

/** 締め処理の 1 回の実行。 */
@Entity
@Table(schema = "billing")
public class BillingRun extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "billing_run")
  @SequenceGenerator(
      name = "billing_run",
      schema = "billing",
      sequenceName = "billing_run_billing_run_id_seq",
      allocationSize = 50)
  @Column(name = "billing_run_id")
  private Long id;

  @NaturalId private String runNumber;
  private LocalDate closingDate;
  private int closingDay;

  @Enumerated(EnumType.STRING)
  private BillingRunStatus status = BillingRunStatus.RUNNING;

  private int invoiceCount;
  private Instant startedAt;
  private Instant completedAt;

  protected BillingRun() {}

  public BillingRun(LocalDate closingDate, long sequence) {
    this.runNumber = "BR-%tY%<tm%<td-%04d".formatted(closingDate, sequence);
    this.closingDate = closingDate;
    this.closingDay = closingDate.getDayOfMonth();
    this.startedAt = BusinessCalendar.now();
  }

  public void complete(int invoices) {
    status = BillingRunStatus.COMPLETED;
    invoiceCount = invoices;
    completedAt = BusinessCalendar.now();
    raise(new BillingRunCompleted(this));
  }

  public Long getId() {
    return id;
  }

  public String getRunNumber() {
    return runNumber;
  }

  public LocalDate getClosingDate() {
    return closingDate;
  }

  public int getClosingDay() {
    return closingDay;
  }

  public BillingRunStatus getStatus() {
    return status;
  }

  public int getInvoiceCount() {
    return invoiceCount;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public Instant getCompletedAt() {
    return completedAt;
  }
}
