package com.awj.o2c.fulfillment;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.sales.CustomerEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicInsert
@DynamicUpdate
@Table(schema = "fulfillment", name = "sales_return_header")
public class SalesReturnHeaderEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "sales_return_id")
  Long id;

  String returnNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "customer_id")
  CustomerEntity customer;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shipment_id")
  ShipmentHeaderEntity shipment;

  String reasonCode;
  String status;
  LocalDate requestedDate;
  LocalDate receivedDate;

  public Long getId() {
    return id;
  }

  public String returnNumber() {
    return returnNumber;
  }
}
