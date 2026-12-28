package com.awj.o2c.fulfillment;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.production.ProductEntity;
import com.awj.o2c.sales.SalesOrderDetailEntity;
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

@Entity
@Table(schema = "fulfillment", name = "shipment_detail")
public class ShipmentDetailEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "shipment_detail_id")
  Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shipment_id")
  ShipmentHeaderEntity shipment;

  int lineNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_order_detail_id")
  SalesOrderDetailEntity salesOrderDetail;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  ProductEntity product;

  BigDecimal quantity;
  BigDecimal standardCost;

  public Long getId() {
    return id;
  }

  public ShipmentHeaderEntity shipment() {
    return shipment;
  }

  public int lineNumber() {
    return lineNumber;
  }

  public ProductEntity product() {
    return product;
  }
}
