package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.billing.InvoiceDetail;
import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.common.Decimals;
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
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Entity
@Table(schema = "fulfillment")
public class SalesReturnDetail extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sales_return_detail")
  @SequenceGenerator(
      name = "sales_return_detail",
      schema = "fulfillment",
      sequenceName = "sales_return_detail_sales_return_detail_id_seq",
      allocationSize = 50)
  @Column(name = "sales_return_detail_id")
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_return_id")
  private SalesReturn salesReturn;

  private int lineNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shipment_detail_id")
  private ShipmentDetail shipmentDetail;

  private BigDecimal quantity;

  @Enumerated(EnumType.STRING)
  private Disposition disposition;

  @OneToMany(mappedBy = "salesReturnDetail")
  private List<InvoiceDetail> invoiceDetails = new ArrayList<>();

  protected SalesReturnDetail() {}

  SalesReturnDetail(
      SalesReturn salesReturn, int lineNumber, ShipmentDetail shipmentDetail, BigDecimal quantity) {
    this.salesReturn = salesReturn;
    this.lineNumber = lineNumber;
    this.shipmentDetail = shipmentDetail;
    this.quantity = Decimals.quantity(quantity);
    shipmentDetail.addReturnDetail(this);
  }

  void setDisposition(Disposition disposition) {
    this.disposition = disposition;
  }

  /** この明細の、有効な赤伝。 */
  public Optional<Invoice> getCreditMemo() {
    return InvoiceDetail.validInvoice(invoiceDetails);
  }

  /** 新しい請求明細を、保存する前から関連に含める。 */
  public void addInvoiceDetail(InvoiceDetail detail) {
    invoiceDetails.add(detail);
  }

  public Long getId() {
    return id;
  }

  public SalesReturn getSalesReturn() {
    return salesReturn;
  }

  public int getLineNumber() {
    return lineNumber;
  }

  public ShipmentDetail getShipmentDetail() {
    return shipmentDetail;
  }

  public BigDecimal getQuantity() {
    return quantity;
  }

  public Disposition getDisposition() {
    return disposition;
  }
}
