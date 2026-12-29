package com.awj.o2c.sales;

import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.PayerNames;
import com.awj.o2c.finance.PaymentTerm;
import com.awj.o2c.production.Product;
import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.hibernate.annotations.NaturalId;

/** 得意先。取引条件と与信を持つ。名称、住所、連絡先は {@link Store} が持ち、版数は得意先だけを使用する。 */
@Entity
@Table(schema = "sales")
public class Customer extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "customer")
  @SequenceGenerator(
      name = "customer",
      schema = "sales",
      sequenceName = "customer_customer_id_seq",
      allocationSize = 50)
  @Column(name = "customer_id")
  private Long id;

  @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST)
  @JoinColumn(name = "store_id")
  private Store store;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "territory_id")
  private SalesTerritory territory;

  @NaturalId private String accountNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "parent_customer_id")
  private Customer parentCustomer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "price_list_id")
  private PriceList priceList;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "payment_term_code")
  private PaymentTerm paymentTerm;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "currency_code")
  private Currency currency;

  @Enumerated(EnumType.STRING)
  private TaxTreatment taxTreatment;

  private BigDecimal creditLimitJpy;

  @Enumerated(EnumType.STRING)
  private CreditStatus creditStatus = CreditStatus.ACTIVE;

  @Enumerated(EnumType.STRING)
  private InvoiceDeliveryMethod invoiceDeliveryMethod;

  private LocalDate onboardedOn;

  @Column(name = "is_active")
  private boolean active;

  /** 正規化した振込名義。 */
  @ElementCollection
  @CollectionTable(
      schema = "ar",
      name = "customer_payer_alias",
      joinColumns = @JoinColumn(name = "customer_id"))
  @Column(name = "payer_name")
  private Set<String> payerAliases = new HashSet<>();

  protected Customer() {}

  /** 取引条件。 */
  public record Terms(
      SalesTerritory territory,
      PriceList priceList,
      PaymentTerm paymentTerm,
      Currency currency,
      TaxTreatment taxTreatment,
      BigDecimal creditLimitJpy,
      InvoiceDeliveryMethod invoiceDeliveryMethod) {}

  public Customer(
      String accountNumber,
      Store store,
      Customer parentCustomer,
      Terms terms,
      LocalDate onboardedOn,
      boolean active) {
    this.accountNumber = accountNumber;
    this.store = store;
    this.parentCustomer = parentCustomer;
    this.territory = terms.territory();
    this.priceList = terms.priceList();
    this.paymentTerm = terms.paymentTerm();
    this.currency = terms.currency();
    this.taxTreatment = terms.taxTreatment();
    this.creditLimitJpy = Decimals.yen(terms.creditLimitJpy());
    this.invoiceDeliveryMethod = terms.invoiceDeliveryMethod();
    this.onboardedOn = onboardedOn;
    this.active = active;
    raise(new CustomerEvent.CustomerCreated(this));
  }

  /** 更新できる項目の新しい値。担当者がいない場合、salesPerson は null である。 */
  public record Changes(
      String name,
      SalesTerritory territory,
      SalesPerson salesPerson,
      PriceList priceList,
      PaymentTerm paymentTerm,
      BigDecimal creditLimitJpy,
      boolean active) {}

  public void update(Changes changes) {
    CustomerResponse before = CustomerResponse.of(this);
    store.setName(changes.name());
    store.setSalesPerson(changes.salesPerson());
    territory = changes.territory();
    priceList = changes.priceList();
    paymentTerm = changes.paymentTerm();
    creditLimitJpy = Decimals.yen(changes.creditLimitJpy());
    active = changes.active();
    touch();
    raise(new CustomerEvent.CustomerUpdated(this, before));
  }

  /** 与信を保留する。以降に確定する受注は、すべて与信保留になる。 */
  public void holdCredit() {
    changeCreditStatus(CreditStatus.ON_HOLD);
  }

  /** 取引を停止する。以降は、新しい受注を登録できない。 */
  public void blockCredit() {
    changeCreditStatus(CreditStatus.BLOCKED);
  }

  /** 保留または停止した与信を再開する。 */
  public void restoreCredit() {
    changeCreditStatus(CreditStatus.ACTIVE);
  }

  private void changeCreditStatus(CreditStatus next) {
    if (creditStatus == next) {
      throw ApiException.invalidState("Customer credit is already " + next);
    }
    CustomerResponse before = CustomerResponse.of(this);
    creditStatus = next;
    touch();
    raise(new CustomerEvent.CustomerUpdated(this, before));
  }

  /** 入金の照合に使用する振込名義を登録する。登録済みの場合は何もしない。 */
  public void addPayerAlias(String payerName) {
    payerAliases.add(PayerNames.normalize(payerName));
  }

  /** 新しい受注を受け付けられることを確認する。 */
  void assertCanOrder() {
    if (!active) throw ApiException.unprocessable("customer-inactive", "Customer is inactive");
    if (creditStatus == CreditStatus.BLOCKED) {
      throw ApiException.unprocessable("customer-blocked", "Customer is blocked for new orders");
    }
    if (!priceList.getCurrency().equals(currency)) {
      throw ApiException.unprocessable(
          "configuration", "Customer currency does not match its price list");
    }
  }

  /** 与信の使用額が限度額の範囲に収まる場合に true を返す。 */
  boolean isWithinCredit(BigDecimal exposureJpy) {
    return creditStatus == CreditStatus.ACTIVE && exposureJpy.compareTo(creditLimitJpy) <= 0;
  }

  /** 商品に適用する消費税の区分。 */
  TaxCategory taxCategoryOf(Product product) {
    return taxTreatment == TaxTreatment.EXPORT ? TaxCategory.EXPORT : product.getTaxCategory();
  }

  public List<String> getPayerAliases() {
    return payerAliases.stream().sorted().toList();
  }

  public boolean isActive() {
    return active;
  }

  public Long getId() {
    return id;
  }

  public Store getStore() {
    return store;
  }

  public SalesTerritory getTerritory() {
    return territory;
  }

  public String getAccountNumber() {
    return accountNumber;
  }

  public Customer getParentCustomer() {
    return parentCustomer;
  }

  public PriceList getPriceList() {
    return priceList;
  }

  public PaymentTerm getPaymentTerm() {
    return paymentTerm;
  }

  public Currency getCurrency() {
    return currency;
  }

  public TaxTreatment getTaxTreatment() {
    return taxTreatment;
  }

  public BigDecimal getCreditLimitJpy() {
    return creditLimitJpy;
  }

  public CreditStatus getCreditStatus() {
    return creditStatus;
  }

  public InvoiceDeliveryMethod getInvoiceDeliveryMethod() {
    return invoiceDeliveryMethod;
  }

  public LocalDate getOnboardedOn() {
    return onboardedOn;
  }
}
