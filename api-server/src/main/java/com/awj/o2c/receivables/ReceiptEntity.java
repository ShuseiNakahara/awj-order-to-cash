package com.awj.o2c.receivables;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.sales.CustomerEntity;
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
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicUpdate
@Table(schema = "ar", name = "receipt")
public class ReceiptEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "receipt_id")
  Long id;

  String receiptNumber;
  LocalDate receiptDate;
  String paymentMethod;
  String bankAccountCode;
  String bankStatementRef;
  String payerName;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  CustomerEntity customer;

  String currencyCode;
  BigDecimal amount;
  String status;

  public Long getId() {
    return id;
  }
}
