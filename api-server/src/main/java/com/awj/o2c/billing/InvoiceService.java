package com.awj.o2c.billing;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.DataScope;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.finance.CompanyRepository;
import com.awj.o2c.fulfillment.SalesReturn;
import com.awj.o2c.fulfillment.SalesReturnRepository;
import com.awj.o2c.fulfillment.SalesReturnStatus;
import com.awj.o2c.fulfillment.Shipment;
import com.awj.o2c.fulfillment.ShipmentDetail;
import com.awj.o2c.fulfillment.ShipmentDetailRepository;
import com.awj.o2c.sales.CurrencyRateService;
import com.awj.o2c.sales.Customer;
import com.awj.o2c.sales.SalesOrder;
import com.awj.o2c.sales.SalesOrderRepository;
import com.awj.o2c.sales.SalesTaxRateRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class InvoiceService {
  private static final Filter<Invoice> FILTER =
      new Filter<Invoice>()
          .updateTime()
          .equal(
              "customer", "customer.accountNumber", v -> ResourceType.CUSTOMER.idOf(v, "customer"));

  private final InvoiceRepository invoices;
  private final SalesOrderRepository orders;
  private final ShipmentDetailRepository shipmentDetails;
  private final SalesReturnRepository salesReturns;
  private final SalesTaxRateRepository taxRates;
  private final CompanyRepository companies;
  private final CurrencyRateService currencyRates;
  private final DataScope scope;

  public InvoiceService(
      InvoiceRepository invoices,
      SalesOrderRepository orders,
      ShipmentDetailRepository shipmentDetails,
      SalesReturnRepository salesReturns,
      SalesTaxRateRepository taxRates,
      CompanyRepository companies,
      CurrencyRateService currencyRates,
      DataScope scope) {
    this.invoices = invoices;
    this.orders = orders;
    this.shipmentDetails = shipmentDetails;
    this.salesReturns = salesReturns;
    this.taxRates = taxRates;
    this.companies = companies;
    this.currencyRates = currencyRates;
    this.scope = scope;
  }

  // ------------------------------------------------------------------ 参照

  public InvoiceResponse get(String invoiceNumber) {
    Invoice invoice =
        invoices
            .findByInvoiceNumber(invoiceNumber)
            .orElseThrow(() -> ApiException.notFound("Invoice", invoiceNumber));
    scope.assertVisible(invoice.getCustomer().getTerritory(), "Invoice", invoiceNumber);
    return InvoiceResponse.of(invoice, companies.get().getInvoiceRegistrationNumber());
  }

  public Page<InvoiceResponse> list(PageRequest page) {
    String registrationNumber = companies.get().getInvoiceRegistrationNumber();
    return invoices.findPage(
        ResourceType.INVOICE,
        scope.<Invoice>visible("customer.territory").and(FILTER.parse(page.filter())),
        page,
        "invoiceNumber",
        Invoice::getInvoiceNumber,
        i -> InvoiceResponse.of(i, registrationNumber));
  }

  // ------------------------------------------------------------------ 発行

  /** 都度請求: 出荷の請求書を発行する。 */
  @Transactional
  public void invoiceShipment(Customer customer, Shipment shipment) {
    save(invoice(customer, shipment.getPostingDate(), shipment.getLines()));
  }

  /** 都度請求: 受け取った返品の赤伝を発行する。 */
  @Transactional
  public void creditReturn(SalesReturn salesReturn) {
    Invoice creditMemo =
        creditMemo(salesReturn.getCustomer(), salesReturn.getReceivedDate(), List.of(salesReturn));
    creditMemo.creditFor(salesReturn);
    save(creditMemo);
  }

  /** 締め請求: 1 件の得意先を締め、発行した請求書と赤伝の件数を返す。 */
  @Transactional
  public int invoicePeriod(Customer customer, BillingRun run) {
    LocalDate closingDate = run.getClosingDate();
    List<ShipmentDetail> shipped = shipmentDetails.findUninvoiced(customer, closingDate);
    List<SalesReturn> returned =
        salesReturns.findByCustomerAndStatusAndReceivedDateLessThanEqual(
            customer, SalesReturnStatus.RECEIVED, closingDate);
    LocalDate periodStart =
        invoices.findLastPeriodEnd(customer).orElse(closingDate.minusMonths(1)).plusDays(1);
    int issued = 0;
    if (!shipped.isEmpty()) {
      Invoice invoice = invoice(customer, closingDate, shipped);
      carryForward(invoice);
      invoice.billedBy(run, periodStart);
      save(invoice);
      issued++;
    }
    if (!returned.isEmpty()) {
      Invoice creditMemo = creditMemo(customer, closingDate, returned);
      creditMemo.billedBy(run, periodStart);
      save(creditMemo);
      issued++;
    }
    return issued;
  }

  private Invoice invoice(Customer customer, LocalDate date, List<ShipmentDetail> lines) {
    return Invoice.ofShipments(
        invoices.nextNumber(),
        customer,
        date,
        currencyRates.transactionCurrency(customer.getCurrency(), date),
        lines,
        taxRates.taxTable());
  }

  private Invoice creditMemo(Customer customer, LocalDate date, List<SalesReturn> returned) {
    return Invoice.ofReturns(
        invoices.nextNumber(),
        customer,
        date,
        currencyRates.transactionCurrency(customer.getCurrency(), date),
        returned,
        taxRates.taxTable());
  }

  private void carryForward(Invoice invoice) {
    Optional<Invoice> last = invoices.findLastPeriodicInvoice(invoice.getCustomer());
    invoice.carryForward(
        last.map(i -> i.getTotals().totalDue()).orElse(BigDecimal.ZERO),
        invoices.sumReceived(
            invoice.getCustomer(),
            last.map(Invoice::getBillingPeriodEnd).orElse(LocalDate.EPOCH),
            invoice.getInvoiceDate()));
  }

  private void save(Invoice invoice) {
    invoices.save(invoice);
    orders.findFullyInvoicedBy(invoice).forEach(SalesOrder::close);
  }
}
