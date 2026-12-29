package com.awj.o2c.sales;

import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.finance.PaymentTerm;
import com.awj.o2c.fulfillment.Shipment;
import com.awj.o2c.person.Address;
import com.awj.o2c.production.Location;
import com.awj.o2c.production.Product;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.hibernate.annotations.NaturalId;

/** 受注。テリトリー、営業担当者、取引条件は受注時点の値を保持する。 */
@Entity
@Table(schema = "sales", name = "sales_order_header")
public class SalesOrder extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sales_order")
  @SequenceGenerator(
      name = "sales_order",
      schema = "sales",
      sequenceName = "sales_order_header_sales_order_id_seq",
      allocationSize = 50)
  @Column(name = "sales_order_id")
  private Long id;

  private LocalDate orderDate;
  private LocalDate dueDate;

  @Enumerated(EnumType.STRING)
  private SalesOrderStatus status;

  @Enumerated(EnumType.STRING)
  @Column(name = "cancel_reason_code")
  private CancelReason cancelReason;

  @Enumerated(EnumType.STRING)
  private OrderChannel orderChannel;

  @NaturalId private String salesOrderNumber;
  private String purchaseOrderNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  private Customer customer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_person_id")
  private SalesPerson salesPerson;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "territory_id")
  private SalesTerritory territory;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "price_list_id")
  private PriceList priceList;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "payment_term_code")
  private PaymentTerm paymentTerm;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "bill_to_address_id")
  private Address billToAddress;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ship_to_address_id")
  private Address shipToAddress;

  @Embedded private TransactionCurrency transactionCurrency;
  @Embedded private DocumentTotals totals = DocumentTotals.of(BigDecimal.ZERO, BigDecimal.ZERO);
  private String comment;

  @OneToMany(mappedBy = "salesOrder", cascade = CascadeType.PERSIST)
  @OrderBy("lineNumber")
  private List<SalesOrderDetail> lines = new ArrayList<>();

  @OneToMany(mappedBy = "salesOrder", cascade = CascadeType.PERSIST)
  private List<SalesOrderStatusHistory> statusHistory = new ArrayList<>();

  @OneToMany(mappedBy = "salesOrder")
  private List<Shipment> shipments = new ArrayList<>();

  protected SalesOrder() {}

  public SalesOrder(
      String salesOrderNumber,
      Customer customer,
      Address billToAddress,
      Address shipToAddress,
      TransactionCurrency transactionCurrency,
      SalesOrderInput in) {
    this.salesOrderNumber = salesOrderNumber;
    this.customer = customer;
    this.billToAddress = billToAddress;
    this.shipToAddress = shipToAddress;
    this.transactionCurrency = transactionCurrency;
    territory = customer.getTerritory();
    salesPerson = customer.getStore().getSalesPerson();
    priceList = customer.getPriceList();
    paymentTerm = customer.getPaymentTerm();
    orderChannel = OrderChannel.valueOf(in.orderChannel());
    purchaseOrderNumber = in.purchaseOrderNumber();
    orderDate = in.orderDate();
    dueDate = in.dueDate();
    comment = in.comment();
    become(SalesOrderStatus.DRAFT);
    raise(new SalesOrderEvent.SalesOrderCreated(this));
  }

  /**
   * 明細を追加し、合計を計算し直す。
   *
   * @param dueDate null の場合は受注の納期を使用する
   */
  public void addLine(
      Product product,
      Location location,
      BigDecimal quantity,
      LinePrice price,
      BigDecimal taxRate,
      LocalDate dueDate) {
    lines.add(
        new SalesOrderDetail(
            this,
            lines.size() + 1,
            product,
            location,
            quantity,
            price,
            taxRate,
            dueDate == null ? this.dueDate : dueDate));
    totals = calculateTotals();
  }

  /** 税額は税率ごとの合計に対して計算し、端数を切り捨てる。 */
  private DocumentTotals calculateTotals() {
    Map<BigDecimal, BigDecimal> taxable = new TreeMap<>();
    lines.forEach(l -> taxable.merge(l.getTaxRate(), l.getLineTotal(), BigDecimal::add));
    return DocumentTotals.of(
        Decimals.sum(taxable.values().stream()),
        Decimals.sum(
            taxable.entrySet().stream().map(e -> getCurrency().tax(e.getValue(), e.getKey()))));
  }

  /** ステータスを変更し、履歴に 1 行を追加する。 */
  private void become(SalesOrderStatus next) {
    statusHistory.add(new SalesOrderStatusHistory(this, status, next));
    status = next;
  }

  /**
   * 受注を確定する。与信の限度額を超える場合は、与信保留にする。
   *
   * @param exposureJpy この受注を含まない、得意先の与信の使用額
   */
  public void confirm(BigDecimal exposureJpy) {
    if (status != SalesOrderStatus.DRAFT)
      throw ApiException.invalidState("Only DRAFT orders can be confirmed");
    BigDecimal amount = Decimals.yen(transactionCurrency.toJpy(totals.totalDue()));
    if (customer.isWithinCredit(exposureJpy.add(amount))) {
      become(SalesOrderStatus.CONFIRMED);
      raise(new SalesOrderEvent.SalesOrderConfirmed(this, amount));
    } else {
      become(SalesOrderStatus.CREDIT_HOLD);
      raise(new SalesOrderEvent.SalesOrderCreditHeld(this, Decimals.yen(exposureJpy), amount));
    }
  }

  public void releaseCreditHold(String releasedBy) {
    if (status != SalesOrderStatus.CREDIT_HOLD)
      throw ApiException.invalidState("Order is not on credit hold");
    if (getCreatedBy().equals(releasedBy)) {
      throw ApiException.forbidden(
          "Segregation of duties: the order's creator cannot release its credit hold");
    }
    become(SalesOrderStatus.CONFIRMED);
    raise(new SalesOrderEvent.SalesOrderCreditReleased(this));
  }

  /** 受注を取り消す。まだ出荷していない出荷指示も取り消す。 */
  public void cancel(CancelReason reason) {
    if (status != SalesOrderStatus.DRAFT
        && status != SalesOrderStatus.CREDIT_HOLD
        && status != SalesOrderStatus.CONFIRMED) {
      throw ApiException.invalidState(
          "Only DRAFT, CREDIT_HOLD or CONFIRMED orders can be cancelled");
    }
    shipments.stream().filter(Shipment::isOpen).forEach(Shipment::cancelWithOrder);
    lines.forEach(SalesOrderDetail::cancel);
    cancelReason = reason;
    become(SalesOrderStatus.CANCELLED);
    raise(new SalesOrderEvent.SalesOrderCancelled(this));
  }

  public boolean isShippable() {
    return status == SalesOrderStatus.CONFIRMED || status == SalesOrderStatus.PARTIALLY_SHIPPED;
  }

  /** 明細の出荷数量をステータスに反映する。 */
  public void shipped() {
    SalesOrderStatus next =
        lines.stream().allMatch(l -> l.getOpenQty().signum() <= 0)
            ? SalesOrderStatus.SHIPPED
            : SalesOrderStatus.PARTIALLY_SHIPPED;
    if (status != next) become(next);
  }

  /** すべて出荷し、すべての出荷明細を請求した受注を完了する。 */
  public void closeIfInvoiced() {
    if (status == SalesOrderStatus.SHIPPED
        && shipments.stream().filter(Shipment::isShipped).allMatch(Shipment::isInvoiced)) {
      become(SalesOrderStatus.CLOSED);
    }
  }

  public Optional<SalesOrderDetail> findLine(int lineNumber) {
    return lines.stream().filter(l -> l.getLineNumber() == lineNumber).findFirst();
  }

  public Currency getCurrency() {
    return transactionCurrency.currency();
  }

  public Long getId() {
    return id;
  }

  public LocalDate getOrderDate() {
    return orderDate;
  }

  public LocalDate getDueDate() {
    return dueDate;
  }

  public SalesOrderStatus getStatus() {
    return status;
  }

  public CancelReason getCancelReason() {
    return cancelReason;
  }

  public OrderChannel getOrderChannel() {
    return orderChannel;
  }

  public String getSalesOrderNumber() {
    return salesOrderNumber;
  }

  public String getPurchaseOrderNumber() {
    return purchaseOrderNumber;
  }

  public Customer getCustomer() {
    return customer;
  }

  public SalesPerson getSalesPerson() {
    return salesPerson;
  }

  public SalesTerritory getTerritory() {
    return territory;
  }

  public PriceList getPriceList() {
    return priceList;
  }

  public PaymentTerm getPaymentTerm() {
    return paymentTerm;
  }

  public Address getBillToAddress() {
    return billToAddress;
  }

  public Address getShipToAddress() {
    return shipToAddress;
  }

  public TransactionCurrency getTransactionCurrency() {
    return transactionCurrency;
  }

  public DocumentTotals getTotals() {
    return totals;
  }

  public List<SalesOrderDetail> getLines() {
    return lines;
  }

  public String getComment() {
    return comment;
  }
}
