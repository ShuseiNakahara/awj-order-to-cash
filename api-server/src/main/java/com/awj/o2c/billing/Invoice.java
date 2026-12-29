package com.awj.o2c.billing;

import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.DocumentNumbers;
import com.awj.o2c.fulfillment.SalesReturn;
import com.awj.o2c.fulfillment.SalesReturnDetail;
import com.awj.o2c.fulfillment.ShipmentDetail;
import com.awj.o2c.person.Address;
import com.awj.o2c.receivables.ReceiptApplication;
import com.awj.o2c.sales.Currency;
import com.awj.o2c.sales.Customer;
import com.awj.o2c.sales.DocumentTotals;
import com.awj.o2c.sales.SalesOrder;
import com.awj.o2c.sales.TaxCategory;
import com.awj.o2c.sales.TaxTable;
import com.awj.o2c.sales.TransactionCurrency;
import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.hibernate.annotations.NaturalId;

/**
 * 請求書と赤伝。赤伝の金額は負の値である。税率は出荷日で決まり、返品には元の出荷日の税率を適用する。 消費税は適格請求書の規則に従い、明細ごとではなく、1 枚につき税率ごとに 1
 * 回だけ端数を切り捨てる。
 */
@Entity
@Table(schema = "billing", name = "invoice_header")
public class Invoice extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "invoice")
  @SequenceGenerator(
      name = "invoice",
      schema = "billing",
      sequenceName = "invoice_header_invoice_id_seq",
      allocationSize = 50)
  @Column(name = "invoice_id")
  private Long id;

  @NaturalId private String invoiceNumber;

  @Enumerated(EnumType.STRING)
  private InvoiceType invoiceType;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  private Customer customer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "bill_to_address_id")
  private Address billToAddress;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "billing_run_id")
  private BillingRun billingRun;

  /** 赤伝の、元の請求書。 */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "original_invoice_id")
  private Invoice originalInvoice;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_return_id")
  private SalesReturn salesReturn;

  private LocalDate billingPeriodStart;
  private LocalDate billingPeriodEnd;
  private LocalDate invoiceDate;
  private LocalDate dueDate;
  @Embedded private TransactionCurrency transactionCurrency;
  @Embedded private DocumentTotals totals;
  private BigDecimal previousBilledAmount;
  private BigDecimal receivedAmount;
  private BigDecimal carriedForwardAmount;

  @Enumerated(EnumType.STRING)
  private InvoiceStatus status;

  private Instant issuedAt;

  @OneToMany(mappedBy = "invoice", cascade = CascadeType.PERSIST)
  @OrderBy("lineNumber")
  private List<InvoiceDetail> lines = new ArrayList<>();

  @ElementCollection
  @CollectionTable(
      schema = "billing",
      name = "invoice_tax_summary",
      joinColumns = @JoinColumn(name = "invoice_id"))
  @OrderBy("taxCategory, taxRate")
  private List<InvoiceTaxSummary> taxSummary = new ArrayList<>();

  @OneToMany(mappedBy = "invoice")
  private List<ReceiptApplication> applications = new ArrayList<>();

  protected Invoice() {}

  private Invoice(
      InvoiceType type,
      long sequence,
      Customer customer,
      LocalDate invoiceDate,
      TransactionCurrency transactionCurrency) {
    this.invoiceNumber =
        DocumentNumbers.format(type == InvoiceType.INVOICE ? "INV" : "CM", invoiceDate, sequence);
    this.invoiceType = type;
    this.customer = customer;
    this.billToAddress = customer.getStore().findAddress("Billing", null).orElseThrow();
    this.invoiceDate = invoiceDate;
    this.dueDate = customer.getPaymentTerm().dueDate(invoiceDate);
    this.transactionCurrency = transactionCurrency;
  }

  /** 出荷明細の請求書を発行する。 */
  static Invoice ofShipments(
      long sequence,
      Customer customer,
      LocalDate invoiceDate,
      TransactionCurrency currency,
      List<ShipmentDetail> shipmentLines,
      TaxTable taxes) {
    Invoice invoice = new Invoice(InvoiceType.INVOICE, sequence, customer, invoiceDate, currency);
    shipmentLines.stream()
        .sorted(
            Comparator.comparing((ShipmentDetail d) -> d.getShipment().getShipDate())
                .thenComparing(ShipmentDetail::getId))
        .forEach(
            d -> invoice.lines.add(new InvoiceDetail(invoice, invoice.nextLineNumber(), d, taxes)));
    invoice.issue();
    return invoice;
  }

  /** 返品明細の赤伝を発行する。 */
  static Invoice ofReturns(
      long sequence,
      Customer customer,
      LocalDate invoiceDate,
      TransactionCurrency currency,
      List<SalesReturn> salesReturns,
      TaxTable taxes) {
    Invoice creditMemo =
        new Invoice(InvoiceType.CREDIT_MEMO, sequence, customer, invoiceDate, currency);
    salesReturns.stream()
        .flatMap(r -> r.getLines().stream())
        .sorted(
            Comparator.comparing((SalesReturnDetail d) -> d.getSalesReturn().getReceivedDate())
                .thenComparing(SalesReturnDetail::getId))
        .forEach(d ->
            creditMemo.lines.add(
                new InvoiceDetail(creditMemo, creditMemo.nextLineNumber(), d, taxes)));
    creditMemo.issue();
    salesReturns.forEach(SalesReturn::close);
    return creditMemo;
  }

  private int nextLineNumber() {
    return lines.size() + 1;
  }

  private void issue() {
    record Rate(TaxCategory category, BigDecimal rate) {}
    Map<Rate, BigDecimal> taxable = new LinkedHashMap<>();
    lines.forEach(l ->
        taxable.merge(
            new Rate(l.getTaxCategory(), l.getTaxRate()), l.getLineTotal(), BigDecimal::add));
    taxable.entrySet().stream()
        .sorted(
            Comparator.comparing((Map.Entry<Rate, BigDecimal> e) -> e.getKey().category().name())
                .thenComparing(e -> e.getKey().rate()))
        .forEach(e ->
            taxSummary.add(
                new InvoiceTaxSummary(
                    e.getKey().category(),
                    e.getKey().rate(),
                    e.getValue(),
                    Decimals.amount(getCurrency().tax(e.getValue(), e.getKey().rate())))));
    totals =
        DocumentTotals.of(
            Decimals.sum(taxSummary.stream().map(InvoiceTaxSummary::taxableAmount)),
            Decimals.sum(taxSummary.stream().map(InvoiceTaxSummary::taxAmt)));
    status = InvoiceStatus.ISSUED;
    issuedAt = BusinessCalendar.now();
    raise(
        invoiceType == InvoiceType.INVOICE
            ? new InvoiceEvent.InvoiceIssued(this)
            : new InvoiceEvent.CreditMemoIssued(this));
  }

  /** 締め処理で発行した請求書または赤伝とし、対象の期間を記録する。 */
  void billedBy(BillingRun run, LocalDate periodStart) {
    billingRun = run;
    billingPeriodStart = periodStart;
    billingPeriodEnd = invoiceDate;
  }

  /** 鏡 (前回請求額からの繰越) を記載する。 */
  void carryForward(BigDecimal previousBilled, BigDecimal received) {
    previousBilledAmount = Decimals.amount(previousBilled);
    receivedAmount = Decimals.amount(received);
    carriedForwardAmount = previousBilledAmount.subtract(receivedAmount);
  }

  /** 返品ごとの赤伝とし、返品された商品を請求した請求書を記録する。複数ある場合は最新のものを記録する。 */
  void creditFor(SalesReturn credited) {
    salesReturn = credited;
    originalInvoice =
        credited.getLines().stream()
            .flatMap(l -> l.getShipmentDetail().getInvoice().stream())
            .max(Comparator.comparing(Invoice::getId))
            .orElse(null);
  }

  /** 請求した商品の受注。 */
  Set<SalesOrder> getSalesOrders() {
    return lines.stream()
        .filter(l -> l.getShipmentDetail() != null)
        .map(l -> l.getShipmentDetail().getShipment().getSalesOrder())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** 新しい消込を、保存する前から関連に含める。 */
  public void addApplication(ReceiptApplication application) {
    applications.add(application);
  }

  /** 消し込まれていない残高。赤伝では負の値になる。 */
  public BigDecimal getOpenAmount() {
    return openAmount(applications.stream());
  }

  /** 基準日の時点の残高。 */
  public BigDecimal getOpenAmountOn(LocalDate asOf) {
    return openAmount(applications.stream().filter(a -> !a.getAppliedDate().isAfter(asOf)));
  }

  private BigDecimal openAmount(Stream<ReceiptApplication> applied) {
    return totals
        .totalDue()
        .subtract(Decimals.sum(applied.map(ReceiptApplication::getAppliedAmount)));
  }

  public Currency getCurrency() {
    return transactionCurrency.currency();
  }

  public Long getId() {
    return id;
  }

  public String getInvoiceNumber() {
    return invoiceNumber;
  }

  public InvoiceType getInvoiceType() {
    return invoiceType;
  }

  public Customer getCustomer() {
    return customer;
  }

  public SalesReturn getSalesReturn() {
    return salesReturn;
  }

  public Address getBillToAddress() {
    return billToAddress;
  }

  public Instant getIssuedAt() {
    return issuedAt;
  }

  public BillingRun getBillingRun() {
    return billingRun;
  }

  public Invoice getOriginalInvoice() {
    return originalInvoice;
  }

  public LocalDate getBillingPeriodStart() {
    return billingPeriodStart;
  }

  public LocalDate getBillingPeriodEnd() {
    return billingPeriodEnd;
  }

  public LocalDate getInvoiceDate() {
    return invoiceDate;
  }

  public LocalDate getDueDate() {
    return dueDate;
  }

  public TransactionCurrency getTransactionCurrency() {
    return transactionCurrency;
  }

  public DocumentTotals getTotals() {
    return totals;
  }

  public BigDecimal getPreviousBilledAmount() {
    return previousBilledAmount;
  }

  public BigDecimal getReceivedAmount() {
    return receivedAmount;
  }

  public BigDecimal getCarriedForwardAmount() {
    return carriedForwardAmount;
  }

  public InvoiceStatus getStatus() {
    return status;
  }

  public List<InvoiceDetail> getLines() {
    return lines;
  }

  public List<InvoiceTaxSummary> getTaxSummary() {
    return taxSummary;
  }
}
