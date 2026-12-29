package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.fulfillment.ShipmentDetail;
import com.awj.o2c.production.Location;
import com.awj.o2c.production.Product;
import com.awj.o2c.production.UnitMeasure;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(schema = "sales")
public class SalesOrderDetail extends AuditedEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sales_order_detail")
  @SequenceGenerator(
      name = "sales_order_detail",
      schema = "sales",
      sequenceName = "sales_order_detail_sales_order_detail_id_seq",
      allocationSize = 50)
  @Column(name = "sales_order_detail_id")
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_order_id")
  private SalesOrder salesOrder;

  private int lineNumber;
  private LocalDate dueDate;
  private BigDecimal orderQty;
  private BigDecimal shippedQty = Decimals.quantity(BigDecimal.ZERO);
  private BigDecimal cancelledQty = Decimals.quantity(BigDecimal.ZERO);

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  private Product product;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "special_offer_id")
  private SpecialOffer specialOffer;

  /** 出荷元。 */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "location_id")
  private Location location;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "unit_measure_code")
  private UnitMeasure unitMeasure;

  private BigDecimal unitListPrice;
  private BigDecimal unitPrice;
  private BigDecimal unitPriceDiscount;
  private BigDecimal lineTotal;

  @Enumerated(EnumType.STRING)
  @Column(name = "tax_category_code")
  private TaxCategory taxCategory;

  private BigDecimal taxRate;

  @Enumerated(EnumType.STRING)
  private SalesOrderLineStatus lineStatus = SalesOrderLineStatus.OPEN;

  @OneToMany(mappedBy = "salesOrderDetail")
  private List<ShipmentDetail> shipmentDetails = new ArrayList<>();

  protected SalesOrderDetail() {}

  SalesOrderDetail(
      SalesOrder salesOrder,
      int lineNumber,
      Product product,
      Location location,
      BigDecimal quantity,
      LinePrice price,
      BigDecimal taxRate,
      LocalDate dueDate) {
    this.salesOrder = salesOrder;
    this.lineNumber = lineNumber;
    this.product = product;
    this.location = location;
    this.unitMeasure = product.getUnitMeasure();
    this.orderQty = Decimals.quantity(quantity);
    this.specialOffer = price.specialOffer();
    this.unitListPrice = Decimals.price(price.unitListPrice());
    this.unitPrice = Decimals.price(price.unitPrice());
    this.unitPriceDiscount = Decimals.price(price.unitPriceDiscount());
    this.lineTotal =
        Decimals.amount(
            salesOrder
                .getCurrency()
                .round(
                    orderQty
                        .multiply(unitPrice)
                        .multiply(BigDecimal.ONE.subtract(unitPriceDiscount))));
    this.taxCategory = salesOrder.getCustomer().taxCategoryOf(product);
    this.taxRate = taxRate;
    this.dueDate = dueDate;
  }

  /** 受注残の数量。 */
  public BigDecimal getOpenQty() {
    return orderQty.subtract(shippedQty).subtract(cancelledQty);
  }

  /** 受注残のうち、まだ出荷指示に含まれていない数量。 */
  public BigDecimal getUnplannedQty() {
    return getOpenQty()
        .subtract(
            Decimals.sum(
                shipmentDetails.stream()
                    .filter(d -> d.getShipment().isOpen())
                    .map(ShipmentDetail::getQuantity)));
  }

  /** 値引き後の単価。請求書に使用する。 */
  public BigDecimal getNetUnitPrice() {
    return Decimals.price(unitPrice.multiply(BigDecimal.ONE.subtract(unitPriceDiscount)));
  }

  public void ship(BigDecimal quantity) {
    shippedQty = shippedQty.add(quantity);
    lineStatus =
        getOpenQty().signum() <= 0
            ? SalesOrderLineStatus.SHIPPED
            : SalesOrderLineStatus.PARTIALLY_SHIPPED;
  }

  void cancel() {
    cancelledQty = orderQty.subtract(shippedQty);
    lineStatus = SalesOrderLineStatus.CANCELLED;
  }

  public SalesOrder getSalesOrder() {
    return salesOrder;
  }

  public int getLineNumber() {
    return lineNumber;
  }

  public BigDecimal getOrderQty() {
    return orderQty;
  }

  public BigDecimal getShippedQty() {
    return shippedQty;
  }

  public BigDecimal getCancelledQty() {
    return cancelledQty;
  }

  public Product getProduct() {
    return product;
  }

  public SpecialOffer getSpecialOffer() {
    return specialOffer;
  }

  public Location getLocation() {
    return location;
  }

  public BigDecimal getUnitListPrice() {
    return unitListPrice;
  }

  public BigDecimal getUnitPrice() {
    return unitPrice;
  }

  public BigDecimal getUnitPriceDiscount() {
    return unitPriceDiscount;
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

  public SalesOrderLineStatus getLineStatus() {
    return lineStatus;
  }

  public LocalDate getDueDate() {
    return dueDate;
  }

  public UnitMeasure getUnitMeasure() {
    return unitMeasure;
  }
}
