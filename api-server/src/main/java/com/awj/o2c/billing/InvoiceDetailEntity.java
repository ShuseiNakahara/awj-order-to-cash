package com.awj.o2c.billing;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.fulfillment.SalesReturnDetailEntity;
import com.awj.o2c.fulfillment.ShipmentDetailEntity;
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
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(schema = "billing", name = "invoice_detail")
public class InvoiceDetailEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "invoice_detail_id")
  Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "invoice_id")
  InvoiceHeaderEntity invoice;

  int lineNumber;
  String sourceType;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shipment_detail_id")
  ShipmentDetailEntity shipmentDetail;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_return_detail_id")
  SalesReturnDetailEntity salesReturnDetail;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id")
  ProductEntity product;

  String description;
  BigDecimal quantity;
  BigDecimal unitPrice;
  BigDecimal lineTotal;
  String taxCategoryCode;
  BigDecimal taxRate;
}
