package com.awj.o2c.billing;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.fulfillment.SalesReturnDetail;
import com.awj.o2c.fulfillment.ShipmentDetail;
import com.awj.o2c.production.Product;
import com.awj.o2c.sales.SalesOrderDetail;
import com.awj.o2c.sales.TaxCategory;
import com.awj.o2c.sales.TaxTable;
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
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Entity
@Table(schema = "billing")
public class InvoiceDetail extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "invoice_detail")
  @SequenceGenerator(
      name = "invoice_detail",
      schema = "billing",
      sequenceName = "invoice_detail_invoice_detail_id_seq",
      allocationSize = 50)
  @Column(name = "invoice_detail_id")
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "invoice_id")
  private Invoice invoice;

  private int lineNumber;

  @Enumerated(EnumType.STRING)
  private InvoiceSourceType sourceType;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shipment_detail_id")
  private ShipmentDetail shipmentDetail;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_return_detail_id")
  private SalesReturnDetail salesReturnDetail;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  private Product product;

  private String description;
  private BigDecimal quantity;
  private BigDecimal unitPrice;
  private BigDecimal lineTotal;

  @Enumerated(EnumType.STRING)
  @Column(name = "tax_category_code")
  private TaxCategory taxCategory;

  private BigDecimal taxRate;

  protected InvoiceDetail() {}

  /** 出荷明細を請求する明細。 */
  InvoiceDetail(Invoice invoice, int lineNumber, ShipmentDetail shipped, TaxTable taxes) {
    this(invoice, lineNumber, InvoiceSourceType.SHIPMENT, shipped, shipped.getQuantity(), taxes);
    shipmentDetail = shipped;
    description = product.getName();
    shipped.addInvoiceDetail(this);
  }

  /** 返品明細の代金を減らす明細。 */
  InvoiceDetail(Invoice invoice, int lineNumber, SalesReturnDetail returned, TaxTable taxes) {
    this(
        invoice,
        lineNumber,
        InvoiceSourceType.RETURN,
        returned.getShipmentDetail(),
        returned.getQuantity().negate(),
        taxes);
    salesReturnDetail = returned;
    description = "返品 " + product.getName();
    returned.addInvoiceDetail(this);
  }

  private InvoiceDetail(
      Invoice invoice,
      int lineNumber,
      InvoiceSourceType sourceType,
      ShipmentDetail shipped,
      BigDecimal quantity,
      TaxTable taxes) {
    SalesOrderDetail ordered = shipped.getSalesOrderDetail();
    this.invoice = invoice;
    this.lineNumber = lineNumber;
    this.sourceType = sourceType;
    this.product = shipped.getProduct();
    this.quantity = quantity;
    this.unitPrice = ordered.getNetUnitPrice();
    this.lineTotal = Decimals.amount(invoice.getCurrency().round(quantity.multiply(unitPrice)));
    this.taxCategory = ordered.getTaxCategory();
    this.taxRate = taxes.rateOn(taxCategory, shipped.getShipment().getShipDate());
  }

  /** 明細のうち、無効にしていない請求書のもの。同じ対象を重複して請求しないため、多くても 1 件である。 */
  public static Optional<Invoice> validInvoice(List<InvoiceDetail> details) {
    return details.stream()
        .map(InvoiceDetail::getInvoice)
        .filter(i -> i.getStatus() != InvoiceStatus.VOID)
        .findFirst();
  }

  public Invoice getInvoice() {
    return invoice;
  }

  public int getLineNumber() {
    return lineNumber;
  }

  public InvoiceSourceType getSourceType() {
    return sourceType;
  }

  public ShipmentDetail getShipmentDetail() {
    return shipmentDetail;
  }

  public SalesReturnDetail getSalesReturnDetail() {
    return salesReturnDetail;
  }

  public Product getProduct() {
    return product;
  }

  public String getDescription() {
    return description;
  }

  public BigDecimal getQuantity() {
    return quantity;
  }

  public BigDecimal getUnitPrice() {
    return unitPrice;
  }

  public BigDecimal getLineTotal() {
    return lineTotal;
  }

  public TaxCategory getTaxCategory() {
    return taxCategory;
  }

  public BigDecimal getTaxRate() {
    return taxRate;
  }
}
