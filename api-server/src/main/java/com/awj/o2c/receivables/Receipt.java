package com.awj.o2c.receivables;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.billing.InvoiceStatus;
import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.sales.Currency;
import com.awj.o2c.sales.Customer;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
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
import org.hibernate.annotations.NaturalId;

/** 入金。得意先を特定した後に、請求書へ消し込む。 */
@Entity
@Table(schema = "ar")
public class Receipt extends AggregateRoot {
  /** この金額 (JPY 換算) を超える WRITE_OFF の消込には、finance.controller が必要である。 */
  static final BigDecimal WRITE_OFF_LIMIT_JPY = new BigDecimal("10000");

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "receipt")
  @SequenceGenerator(
      name = "receipt",
      schema = "ar",
      sequenceName = "receipt_receipt_id_seq",
      allocationSize = 50)
  @Column(name = "receipt_id")
  private Long id;

  @NaturalId private String receiptNumber;
  private LocalDate receiptDate;

  @Enumerated(EnumType.STRING)
  private PaymentMethod paymentMethod;

  private String bankAccountCode;
  private String bankStatementRef;
  private String payerName;

  /** 得意先を特定するまでは null になる。 */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  private Customer customer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "currency_code")
  private Currency currency;

  private BigDecimal amount;

  @Enumerated(EnumType.STRING)
  private ReceiptStatus status;

  @OneToMany(mappedBy = "receipt", cascade = CascadeType.PERSIST)
  @OrderBy("id")
  private List<ReceiptApplication> applications = new ArrayList<>();

  protected Receipt() {}

  /**
   * @param customer 振込名義から特定した得意先。特定できない場合は null
   */
  public Receipt(
      String receiptNumber,
      ReceiptInput in,
      BigDecimal amount,
      Currency currency,
      Customer customer) {
    this.receiptNumber = receiptNumber;
    this.receiptDate = in.receiptDate();
    this.paymentMethod = PaymentMethod.valueOf(in.paymentMethod());
    this.bankAccountCode = in.bankAccountCode();
    this.bankStatementRef = in.bankStatementReference();
    this.payerName = in.payer();
    this.amount = Decimals.amount(amount);
    this.currency = currency;
    this.customer = customer;
    this.status = customer == null ? ReceiptStatus.UNIDENTIFIED : ReceiptStatus.UNAPPLIED;
    raise(new ReceiptEvent.ReceiptRegistered(this));
  }

  public void identify(Customer identified) {
    customer = identified;
    status = ReceiptStatus.UNAPPLIED;
    raise(new ReceiptEvent.ReceiptIdentified(this));
  }

  public boolean isIdentified() {
    return status != ReceiptStatus.UNIDENTIFIED;
  }

  /**
   * 請求書または赤伝に消し込む。
   *
   * @param value 消し込む金額。赤伝でも正の値で指定する
   * @param mayWriteOffLargeAmounts 上限を超える WRITE_OFF を許可する
   */
  void settle(
      Invoice invoice,
      ApplicationType type,
      BigDecimal value,
      LocalDate date,
      boolean mayWriteOffLargeAmounts) {
    boolean creditMemo = type == ApplicationType.CREDIT_MEMO;
    assertSettles(invoice, type);
    // 赤伝の請求残は負の値である
    BigDecimal open = creditMemo ? invoice.getOpenAmount().negate() : invoice.getOpenAmount();
    if (value.compareTo(open) > 0) {
      throw ApiException.unprocessable(
          "over-application",
          (creditMemo ? "Credit memo " : "Invoice ")
              + invoice.getInvoiceNumber()
              + " has only "
              + open.toPlainString()
              + " open");
    }
    if (type == ApplicationType.WRITE_OFF
        && !mayWriteOffLargeAmounts
        && invoice.getTransactionCurrency().toJpy(value).compareTo(WRITE_OFF_LIMIT_JPY) > 0) {
      throw ApiException.forbidden(
          "Write-offs above " + WRITE_OFF_LIMIT_JPY + " JPY require finance.controller");
    }
    applications.add(
        new ReceiptApplication(this, invoice, type, creditMemo ? value.negate() : value, date));
  }

  private void assertSettles(Invoice invoice, ApplicationType type) {
    if (!invoice.getCustomer().equals(customer)) {
      throw ApiException.unprocessable("customer-mismatch", "Invoice belongs to another customer");
    }
    if (invoice.getStatus() != InvoiceStatus.ISSUED
        || invoice.getInvoiceType() != type.invoiceType()) {
      throw ApiException.unprocessable(
          "not-applicable",
          type == ApplicationType.CREDIT_MEMO
              ? "CREDIT_MEMO applications settle issued credit memos only"
              : "Only issued invoices can be settled");
    }
    if (!invoice.getCurrency().equals(currency))
      throw ApiException.unprocessable("currency", "Currency mismatch");
  }

  /** 請求書に対応付けずに、前受金または仮受金とする。 */
  void hold(ApplicationType type, BigDecimal value, LocalDate date) {
    applications.add(new ReceiptApplication(this, null, type, value, date));
  }

  /** 以前の消込を、符号を反転した金額の消込で取り消す。 */
  void reverse(ReceiptApplication original, LocalDate date) {
    if (!original.getReceipt().getId().equals(id))
      throw ApiException.unprocessable("reversal", "Application belongs to another receipt");
    if (original.getReversesApplication() != null
        || applications.stream().anyMatch(a -> original.equals(a.getReversesApplication()))) {
      throw ApiException.unprocessable(
          "reversal", "Application is already reversed or is itself a reversal");
    }
    applications.add(original.reversedOn(date));
  }

  /**
   * 消込の結果をステータスに反映する。
   *
   * @param added 追加した消込
   */
  void applied(List<ReceiptApplication> added) {
    BigDecimal unapplied = getUnappliedAmount();
    if (unapplied.signum() < 0) {
      throw ApiException.unprocessable(
          "over-application", "Applications exceed the receipt amount");
    }
    if (unapplied.signum() == 0) status = ReceiptStatus.APPLIED;
    else if (unapplied.compareTo(amount) == 0) status = ReceiptStatus.UNAPPLIED;
    else status = ReceiptStatus.PARTIALLY_APPLIED;
    raise(new ReceiptEvent.ReceiptApplied(this, added));
  }

  /** まだ充当していない入金額。 */
  public BigDecimal getUnappliedAmount() {
    return amount.subtract(
        Decimals.sum(
            applications.stream()
                .filter(a -> a.getApplicationType().consumesCash())
                .map(ReceiptApplication::getAppliedAmount)));
  }

  public Long getId() {
    return id;
  }

  public String getReceiptNumber() {
    return receiptNumber;
  }

  public LocalDate getReceiptDate() {
    return receiptDate;
  }

  public PaymentMethod getPaymentMethod() {
    return paymentMethod;
  }

  public String getBankAccountCode() {
    return bankAccountCode;
  }

  public String getBankStatementRef() {
    return bankStatementRef;
  }

  public String getPayerName() {
    return payerName;
  }

  public Customer getCustomer() {
    return customer;
  }

  public Currency getCurrency() {
    return currency;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public ReceiptStatus getStatus() {
    return status;
  }

  public List<ReceiptApplication> getApplications() {
    return applications;
  }
}
