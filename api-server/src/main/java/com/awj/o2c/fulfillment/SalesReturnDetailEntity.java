package com.awj.o2c.fulfillment;

import com.awj.o2c.common.AuditedEntity;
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
@Table(schema = "fulfillment", name = "sales_return_detail")
public class SalesReturnDetailEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "sales_return_detail_id")
  Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_return_id")
  SalesReturnHeaderEntity salesReturn;

  int lineNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shipment_detail_id")
  ShipmentDetailEntity shipmentDetail;

  BigDecimal quantity;
  String disposition;

  public Long getId() {
    return id;
  }

  public SalesReturnHeaderEntity salesReturn() {
    return salesReturn;
  }
}
