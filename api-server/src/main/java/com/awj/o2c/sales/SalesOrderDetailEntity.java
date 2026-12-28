package com.awj.o2c.sales;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.production.LocationEntity;
import com.awj.o2c.production.ProductEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicInsert
@DynamicUpdate
@Table(schema = "sales", name = "sales_order_detail")
public class SalesOrderDetailEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "sales_order_detail_id")
  Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_order_id")
  SalesOrderHeaderEntity salesOrder;

  int lineNumber;
  LocalDate dueDate;
  BigDecimal orderQty;
  BigDecimal shippedQty;
  BigDecimal cancelledQty;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  ProductEntity product;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "special_offer_id")
  SpecialOfferEntity specialOffer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "location_id")
  LocationEntity location;

  String unitMeasureCode;
  BigDecimal unitListPrice;
  BigDecimal unitPrice;
  BigDecimal unitPriceDiscount;
  BigDecimal lineTotal;
  String taxCategoryCode;
  BigDecimal taxRate;
  String lineStatus;

  public Long getId() {
    return id;
  }

  public int lineNumber() {
    return lineNumber;
  }

  public ProductEntity product() {
    return product;
  }

  /** 受注残の数量。 */
  public BigDecimal openQty() {
    return orderQty.subtract(shippedQty).subtract(cancelledQty);
  }

  public void ship(BigDecimal quantity) {
    shippedQty = shippedQty.add(quantity);
    lineStatus = openQty().signum() <= 0 ? "SHIPPED" : "PARTIALLY_SHIPPED";
  }
}
