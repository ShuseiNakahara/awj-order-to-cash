package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.finance.PaymentTermEntity;
import com.awj.o2c.person.AddressEntity;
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
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicInsert
@DynamicUpdate
@Table(schema = "sales", name = "sales_order_header")
public class SalesOrderHeaderEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "sales_order_id")
  Long id;

  LocalDate orderDate;
  LocalDate dueDate;
  String status;
  String cancelReasonCode;
  String orderChannel;
  String salesOrderNumber;
  String purchaseOrderNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  CustomerEntity customer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_person_id")
  SalesPersonEntity salesPerson;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "territory_id")
  SalesTerritoryEntity territory;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "price_list_id")
  PriceListEntity priceList;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "payment_term_code")
  PaymentTermEntity paymentTerm;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "bill_to_address_id")
  AddressEntity billToAddress;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ship_to_address_id")
  AddressEntity shipToAddress;

  String currencyCode;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "currency_rate_id")
  CurrencyRateEntity currencyRate;

  BigDecimal exchangeRateToJpy;
  BigDecimal subTotal;
  BigDecimal taxAmt;
  BigDecimal totalDue;
  String comment;

  public Long getId() {
    return id;
  }

  public LocalDate orderDate() {
    return orderDate;
  }

  public String status() {
    return status;
  }

  public String salesOrderNumber() {
    return salesOrderNumber;
  }

  public CustomerEntity customer() {
    return customer;
  }

  public SalesTerritoryEntity territory() {
    return territory;
  }

  public AddressEntity shipToAddress() {
    return shipToAddress;
  }

  /** 受注を出荷できる状態であるか。 */
  public boolean isShippable() {
    return status.equals("CONFIRMED") || status.equals("PARTIALLY_SHIPPED");
  }

  public void shipped(boolean completely) {
    status = completely ? "SHIPPED" : "PARTIALLY_SHIPPED";
  }
}
