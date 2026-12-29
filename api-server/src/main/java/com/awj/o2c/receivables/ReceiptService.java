package com.awj.o2c.receivables;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.billing.InvoiceRepository;
import com.awj.o2c.billing.InvoiceStatus;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.CurrentPrincipal;
import com.awj.o2c.common.DataScope;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.DocumentNumbers;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.PayerNames;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.common.Roles;
import com.awj.o2c.common.Specs;
import com.awj.o2c.sales.Currency;
import com.awj.o2c.sales.Customer;
import com.awj.o2c.sales.CustomerRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ReceiptService {
  private static final Filter<Receipt> FILTER = new Filter<Receipt>().updateTime();
  private static final Filter<Invoice> OPEN_ITEM_FILTER =
      new Filter<Invoice>()
          .equal(
              "customer", "customer.accountNumber", v -> ResourceType.CUSTOMER.idOf(v, "customer"));

  private final ReceiptRepository receipts;
  private final ReceiptApplicationRepository applications;
  private final InvoiceRepository invoices;
  private final CustomerRepository customers;
  private final References references;
  private final DataScope scope;

  public ReceiptService(
      ReceiptRepository receipts,
      ReceiptApplicationRepository applications,
      InvoiceRepository invoices,
      CustomerRepository customers,
      References references,
      DataScope scope) {
    this.receipts = receipts;
    this.applications = applications;
    this.invoices = invoices;
    this.customers = customers;
    this.references = references;
    this.scope = scope;
  }

  private static Receipt found(Optional<Receipt> receipt, String receiptNumber) {
    return receipt.orElseThrow(() -> ApiException.notFound("Receipt", receiptNumber));
  }

  private void assertVisible(Receipt r) {
    scope.assertVisible(
        r.getCustomer() == null ? null : r.getCustomer().getTerritory(),
        "Receipt",
        r.getReceiptNumber());
  }

  public ReceiptResponse get(String receiptNumber) {
    Receipt receipt = found(receipts.findByReceiptNumber(receiptNumber), receiptNumber);
    assertVisible(receipt);
    return ReceiptResponse.of(receipt);
  }

  public Page<ReceiptResponse> list(PageRequest page) {
    return receipts.findPage(
        ResourceType.RECEIPT,
        scope.<Receipt>visible("customer.territory").and(FILTER.parse(page.filter())),
        page,
        "receiptNumber",
        Receipt::getReceiptNumber,
        ReceiptResponse::of);
  }

  /** 入金を登録する。振込名義から得意先を 1 件に絞れる場合は、同時に特定する。 */
  @Transactional
  public ReceiptResponse create(ReceiptInput in) {
    String currencyCode = in.amount().currencyCode();
    BigDecimal amount = Decimals.positive("amount", in.amount(), currencyCode);
    List<Customer> payers = customers.findPayers(PayerNames.normalize(in.payer()), currencyCode);
    Receipt receipt =
        new Receipt(
            DocumentNumbers.format("RC", in.receiptDate(), receipts.nextNumber()),
            in,
            amount,
            references.reference(Currency.class, currencyCode),
            payers.size() == 1 ? payers.getFirst() : null);
    return ReceiptResponse.of(receipts.saveAndFlush(receipt));
  }

  @Transactional
  public ReceiptResponse identify(String receiptNumber, int expectedVersion, IdentifyInput in) {
    Receipt receipt = found(receipts.findByReceiptNumber(receiptNumber), receiptNumber);
    ETags.check(expectedVersion, receipt, "Receipt");
    if (receipt.isIdentified()) throw ApiException.invalidState("Receipt is already identified");
    Customer customer =
        customers
            .findByAccountNumberAndCurrency(
                ResourceType.CUSTOMER.idOf(in.customer(), "customer"), receipt.getCurrency())
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "unknown-reference",
                    "No customer '"
                        + in.customer()
                        + "' with currency "
                        + receipt.getCurrency().getCurrencyCode()));
    receipt.identify(customer);
    if (Boolean.TRUE.equals(in.registerPayerAlias())) {
      customer.addPayerAlias(receipt.getPayerName());
    }
    assertVisible(receipt);
    return ReceiptResponse.of(receipts.saveAndFlush(receipt));
  }

  // ------------------------------------------------------------------ 消込

  @Transactional
  public ReceiptResponse apply(String receiptNumber, ApplyInput in) {
    Receipt receipt = found(receipts.findWithLockByReceiptNumber(receiptNumber), receiptNumber);
    assertVisible(receipt);
    if (!receipt.isIdentified()) {
      throw ApiException.invalidState("Identify the customer before applying the receipt");
    }
    int before = receipt.getApplications().size();
    in.applications().forEach(a -> apply(receipt, a));
    receipt.applied(
        List.copyOf(receipt.getApplications().subList(before, receipt.getApplications().size())));
    return ReceiptResponse.of(receipts.saveAndFlush(receipt));
  }

  private void apply(Receipt receipt, ApplyInput.Application a) {
    if (a.reversedApplicationId() != null) {
      receipt.reverse(
          Optional.of(a.reversedApplicationId())
              .filter(id -> id.matches("[0-9]{1,18}"))
              .flatMap(id -> applications.findById(Long.valueOf(id)))
              .orElseThrow(() ->
                  ApiException.unknownReference(
                      "reversedApplicationId", a.reversedApplicationId())),
          a.appliedDate());
      return;
    }
    ApplicationType type = ApplicationType.valueOf(a.applicationType());
    BigDecimal amount =
        Decimals.positive(
            "appliedAmount", a.appliedAmount(), receipt.getCurrency().getCurrencyCode());
    if (!type.settlesInvoice()) {
      receipt.hold(type, amount, a.appliedDate());
      return;
    }
    if (a.invoice() == null) throw ApiException.badRequest(type + " requires invoice");
    receipt.settle(
        invoices
            .findWithLockByInvoiceNumber(ResourceType.INVOICE.idOf(a.invoice(), "invoice"))
            .orElseThrow(() -> ApiException.unknownReference("invoice", a.invoice())),
        type,
        amount,
        a.appliedDate(),
        CurrentPrincipal.get().hasAnyRole(Roles.FINANCE, Roles.ADMIN));
  }

  // -------------------------------------------------------- 未消込の請求書

  /** 基準日の時点で残高がある請求書と赤伝を、番号の順に返す。 */
  public Page<OpenItem> openItems(PageRequest page) {
    LocalDate asOf = page.asOf() == null ? BusinessCalendar.today() : page.asOf();
    return invoices.findPageByKey(
        ResourceType.OPEN_ITEM,
        open(asOf).and(OPEN_ITEM_FILTER.parse(page.filter())),
        page,
        "invoiceNumber",
        Invoice::getInvoiceNumber,
        i -> OpenItem.of(i, asOf));
  }

  public OpenItem openItem(String invoiceNumber, LocalDate asOfParam) {
    LocalDate asOf = asOfParam == null ? BusinessCalendar.today() : asOfParam;
    return invoices
        .findOne(open(asOf).and(Specs.equal("invoiceNumber", invoiceNumber)))
        .map(i -> OpenItem.of(i, asOf))
        .orElseThrow(() -> ApiException.notFound("Open item", invoiceNumber));
  }

  private Specification<Invoice> open(LocalDate asOf) {
    return scope
        .<Invoice>visible("customer.territory")
        .and(Specs.equal("status", InvoiceStatus.ISSUED))
        .and(Specs.atMost("invoiceDate", asOf))
        .and(OpenItem.openOn(asOf));
  }
}
