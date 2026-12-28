package com.awj.o2c.receivables;

import com.awj.o2c.billing.InvoiceHeaderEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Immutable;

/** 消込。追加専用で、取り消しは符号を反転した新しい行で行う。監査列は作成者と作成日時だけを持つ。 */
@Entity
@Immutable
@Table(schema = "ar", name = "receipt_application")
public class ReceiptApplicationEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "receipt_application_id")
  Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "receipt_id")
  ReceiptEntity receipt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "invoice_id")
  InvoiceHeaderEntity invoice;

  String applicationType;
  BigDecimal appliedAmount;
  LocalDate appliedDate;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "reverses_application_id")
  ReceiptApplicationEntity reversesApplication;

  @Column(insertable = false)
  OffsetDateTime createdAt;

  String createdBy;

  public Long getId() {
    return id;
  }
}
