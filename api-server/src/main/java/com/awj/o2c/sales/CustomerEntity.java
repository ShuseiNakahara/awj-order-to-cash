package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.finance.PaymentTermEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.DynamicInsert;

@Entity
@DynamicInsert
@Table(schema = "sales", name = "customer")
public class CustomerEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "customer_id")
  Long id;

  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "store_id")
  StoreEntity store;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "territory_id")
  SalesTerritoryEntity territory;

  String accountNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "parent_customer_id")
  CustomerEntity parentCustomer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "price_list_id")
  PriceListEntity priceList;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "payment_term_code")
  PaymentTermEntity paymentTerm;

  String currencyCode;
  String taxTreatment;
  BigDecimal creditLimitJpy;
  String creditStatus;
  String invoiceDeliveryMethod;
  LocalDate onboardedOn;

  @Column(name = "is_active")
  Boolean active;

  public Long getId() {
    return id;
  }

  public StoreEntity store() {
    return store;
  }

  public SalesTerritoryEntity territory() {
    return territory;
  }

  public String accountNumber() {
    return accountNumber;
  }

  public PriceListEntity priceList() {
    return priceList;
  }

  public PaymentTermEntity paymentTerm() {
    return paymentTerm;
  }

  public String currencyCode() {
    return currencyCode;
  }

  public String taxTreatment() {
    return taxTreatment;
  }

  public BigDecimal creditLimitJpy() {
    return creditLimitJpy;
  }

  public String creditStatus() {
    return creditStatus;
  }

  public Boolean active() {
    return active;
  }
}
