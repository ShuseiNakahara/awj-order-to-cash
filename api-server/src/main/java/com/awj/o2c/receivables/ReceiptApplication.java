package com.awj.o2c.receivables;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.common.Decimals;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.Immutable;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** 消込。追加だけを行う。誤った消込は、符号を反転した金額の新しい行で取り消す。 */
@Entity
@Immutable
@EntityListeners(AuditingEntityListener.class)
@Table(schema = "ar")
public class ReceiptApplication {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "receipt_application")
  @SequenceGenerator(
      name = "receipt_application",
      schema = "ar",
      sequenceName = "receipt_application_receipt_application_id_seq",
      allocationSize = 50)
  @Column(name = "receipt_application_id")
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "receipt_id")
  private Receipt receipt;

  /** 前受金と仮受金では null になる。 */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "invoice_id")
  private Invoice invoice;

  @Enumerated(EnumType.STRING)
  private ApplicationType applicationType;

  private BigDecimal appliedAmount;
  private LocalDate appliedDate;

  /** この行が取り消す消込。 */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "reverses_application_id")
  private ReceiptApplication reversesApplication;

  @CreatedDate private Instant createdAt;
  @CreatedBy private String createdBy;

  protected ReceiptApplication() {}

  ReceiptApplication(
      Receipt receipt, Invoice invoice, ApplicationType type, BigDecimal amount, LocalDate date) {
    this.receipt = receipt;
    this.invoice = invoice;
    this.applicationType = type;
    this.appliedAmount = Decimals.amount(amount);
    this.appliedDate = date;
    if (invoice != null) invoice.addApplication(this);
  }

  /** この消込を取り消す行。 */
  ReceiptApplication reversedOn(LocalDate date) {
    ReceiptApplication reversal =
        new ReceiptApplication(receipt, invoice, applicationType, appliedAmount.negate(), date);
    reversal.reversesApplication = this;
    return reversal;
  }

  public Long getId() {
    return id;
  }

  public Receipt getReceipt() {
    return receipt;
  }

  public Invoice getInvoice() {
    return invoice;
  }

  public ApplicationType getApplicationType() {
    return applicationType;
  }

  public BigDecimal getAppliedAmount() {
    return appliedAmount;
  }

  public LocalDate getAppliedDate() {
    return appliedDate;
  }

  public ReceiptApplication getReversesApplication() {
    return reversesApplication;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }
}
