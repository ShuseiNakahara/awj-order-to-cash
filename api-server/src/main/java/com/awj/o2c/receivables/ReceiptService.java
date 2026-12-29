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
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.PayerNames;
import com.awj.o2c.common.References;
import com.awj.o2c.common.Roles;
import com.awj.o2c.common.Specs;
import com.awj.o2c.sales.Currency;
import com.awj.o2c.sales.Customer;
import com.awj.o2c.sales.CustomerRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ReceiptService {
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
        scope.visible("customer.territory"),
        page,
        "receiptNumber",
        Receipt::getReceiptNumber,
        ReceiptResponse::of);
  }

  /** 入金を登録する。振込名義から得意先を 1 件に絞れる場合は、同時に特定する。 */
  @Transactional
  public ReceiptResponse create(ReceiptInput in) {
    BigDecimal amount = Decimals.positive("amount", in.amount());
    List<Customer> payers =
        customers.findPayers(PayerNames.normalize(in.payerName()), in.currencyCode());
    Receipt receipt =
        new Receipt(
            DocumentNumbers.format("RC", in.receiptDate(), receipts.nextNumber()),
            in,
            amount,
            references.reference(Currency.class, in.currencyCode()),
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
            .findByAccountNumberAndCurrency(in.accountNumber(), receipt.getCurrency())
            .orElseThrow(() ->
                ApiException.unprocessable(
                    "unknown-reference",
                    "No customer '"
                        + in.accountNumber()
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
    if (a.reversesApplicationId() != null) {
      receipt.reverse(
          applications
              .findById(a.reversesApplicationId())
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference", "Unknown application " + a.reversesApplicationId())),
          a.appliedDate());
      return;
    }
    ApplicationType type = ApplicationType.valueOf(a.applicationType());
    BigDecimal amount = Decimals.positive("appliedAmount", a.appliedAmount());
    if (!type.settlesInvoice()) {
      receipt.hold(type, amount, a.appliedDate());
      return;
    }
    if (a.invoiceNumber() == null) throw ApiException.badRequest(type + " requires invoiceNumber");
    receipt.settle(
        invoices
            .findWithLockByInvoiceNumber(a.invoiceNumber())
            .orElseThrow(() -> ApiException.unknownReference("invoiceNumber", a.invoiceNumber())),
        type,
        amount,
        a.appliedDate(),
        CurrentPrincipal.get().hasAnyRole(Roles.FINANCE, Roles.ADMIN));
  }

  // -------------------------------------------------------- 未消込の請求書

  /** 基準日の時点で残高がある請求書と赤伝を、番号の順に返す。 */
  public Page<OpenItem> openItems(
      String accountNumber, LocalDate asOfParam, String cursor, Integer limitParam) {
    int limit = PageRequest.limit(limitParam);
    LocalDate asOf = asOfParam == null ? BusinessCalendar.today() : asOfParam;
    Specification<Invoice> open =
        scope
            .<Invoice>visible("customer.territory")
            .and(Specs.equal("status", InvoiceStatus.ISSUED))
            .and(Specs.atMost("invoiceDate", asOf))
            .and(Specs.equal("customer.accountNumber", accountNumber))
            .and(Specs.after("invoiceNumber", cursor))
            .and(OpenItem.openOn(asOf));
    return Page.byKey(
        invoices.findBy(
            open,
            q -> q.sortBy(Sort.by("invoiceNumber")).limit(limit).scroll(ScrollPosition.offset())),
        i -> OpenItem.of(i, asOf),
        Invoice::getInvoiceNumber);
  }
}
