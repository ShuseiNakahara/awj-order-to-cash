package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.billing.InvoiceDetail;
import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.production.Product;
import com.awj.o2c.sales.SalesOrderDetail;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Entity
@Table(schema = "fulfillment")
public class ShipmentDetail extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "shipment_detail")
  @SequenceGenerator(
      name = "shipment_detail",
      schema = "fulfillment",
      sequenceName = "shipment_detail_shipment_detail_id_seq",
      allocationSize = 50)
  @Column(name = "shipment_detail_id")
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shipment_id")
  private Shipment shipment;

  private int lineNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_order_detail_id")
  private SalesOrderDetail salesOrderDetail;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  private Product product;

  private BigDecimal quantity;

  /** 予定日の標準原価。出荷すると、出荷日の標準原価 (売上原価) になる。 */
  private BigDecimal standardCost;

  @OneToMany(mappedBy = "shipmentDetail")
  private List<InvoiceDetail> invoiceDetails = new ArrayList<>();

  @OneToMany(mappedBy = "shipmentDetail")
  private List<SalesReturnDetail> returnDetails = new ArrayList<>();

  protected ShipmentDetail() {}

  ShipmentDetail(
      Shipment shipment, int lineNumber, SalesOrderDetail salesOrderDetail, BigDecimal quantity) {
    this.shipment = shipment;
    this.lineNumber = lineNumber;
    this.salesOrderDetail = salesOrderDetail;
    this.product = salesOrderDetail.getProduct();
    this.quantity = Decimals.quantity(quantity);
    this.standardCost = product.standardCostOn(shipment.getPlannedShipDate());
  }

  void ship() {
    standardCost = product.standardCostOn(shipment.getShipDate());
    salesOrderDetail.ship(quantity);
  }

  /** この明細を請求した、有効な請求書。 */
  public Optional<Invoice> getInvoice() {
    return InvoiceDetail.validInvoice(invoiceDetails);
  }

  /** 返品できる数量。却下した返品は数えない。 */
  public BigDecimal getReturnableQty() {
    return quantity.subtract(
        Decimals.sum(
            returnDetails.stream()
                .filter(r -> !r.getSalesReturn().isRejected())
                .map(SalesReturnDetail::getQuantity)));
  }

  /** 新しい請求明細を、保存する前から関連に含める。 */
  public void addInvoiceDetail(InvoiceDetail detail) {
    invoiceDetails.add(detail);
  }

  void addReturnDetail(SalesReturnDetail detail) {
    returnDetails.add(detail);
  }

  public Long getId() {
    return id;
  }

  public Shipment getShipment() {
    return shipment;
  }

  public int getLineNumber() {
    return lineNumber;
  }

  public SalesOrderDetail getSalesOrderDetail() {
    return salesOrderDetail;
  }

  public Product getProduct() {
    return product;
  }

  public BigDecimal getQuantity() {
    return quantity;
  }

  public BigDecimal getStandardCost() {
    return standardCost;
  }
}
