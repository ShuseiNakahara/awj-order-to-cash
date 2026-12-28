package com.awj.o2c.billing;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.fulfillment.SalesReturnHeaderEntity;
import com.awj.o2c.person.AddressEntity;
import com.awj.o2c.sales.CurrencyRateEntity;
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
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicInsert;

/** 請求書と赤伝。赤伝の金額は負の値である。 */
@Entity
@DynamicInsert
@Table(schema = "billing", name = "invoice_header")
public class InvoiceHeaderEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "invoice_id")
  Long id;

  String invoiceNumber;
  String invoiceType;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  CustomerEntity customer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "bill_to_address_id")
  AddressEntity billToAddress;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "billing_run_id")
  BillingRunEntity billingRun;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "original_invoice_id")
  InvoiceHeaderEntity originalInvoice;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_return_id")
  SalesReturnHeaderEntity salesReturn;

  LocalDate billingPeriodStart;
  LocalDate billingPeriodEnd;
  LocalDate invoiceDate;
  LocalDate dueDate;
  String currencyCode;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "currency_rate_id")
  CurrencyRateEntity currencyRate;

  BigDecimal exchangeRateToJpy;
  BigDecimal subTotal;
  BigDecimal taxAmt;
  BigDecimal totalDue;
  BigDecimal previousBilledAmount;
  BigDecimal receivedAmount;
  BigDecimal carriedForwardAmount;
  String status;
  OffsetDateTime issuedAt;

  public Long getId() {
    return id;
  }

  public String invoiceNumber() {
    return invoiceNumber;
  }

  public String invoiceType() {
    return invoiceType;
  }

  public CustomerEntity customer() {
    return customer;
  }

  public String currencyCode() {
    return currencyCode;
  }

  public BigDecimal exchangeRateToJpy() {
    return exchangeRateToJpy;
  }

  public BigDecimal totalDue() {
    return totalDue;
  }

  public String status() {
    return status;
  }
}
