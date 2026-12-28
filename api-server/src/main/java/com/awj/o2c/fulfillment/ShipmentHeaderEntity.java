package com.awj.o2c.fulfillment;

import com.awj.o2c.common.AuditedEntity;
import com.awj.o2c.person.AddressEntity;
import com.awj.o2c.production.LocationEntity;
import com.awj.o2c.production.ShipMethodEntity;
import com.awj.o2c.sales.SalesOrderHeaderEntity;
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
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicInsert
@DynamicUpdate
@Table(schema = "fulfillment", name = "shipment_header")
public class ShipmentHeaderEntity extends AuditedEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "shipment_id")
  Long id;

  String shipmentNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_order_id")
  SalesOrderHeaderEntity salesOrder;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "location_id")
  LocationEntity location;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ship_to_address_id")
  AddressEntity shipToAddress;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ship_method_id")
  ShipMethodEntity shipMethod;

  String trackingNumber;
  String status;
  LocalDate plannedShipDate;
  LocalDate shipDate;
  LocalDate postingDate;
  OffsetDateTime pickedAt;
  OffsetDateTime shippedAt;
  OffsetDateTime deliveredAt;

  public Long getId() {
    return id;
  }

  public String shipmentNumber() {
    return shipmentNumber;
  }

  public SalesOrderHeaderEntity salesOrder() {
    return salesOrder;
  }

  /** まだ出荷していない。 */
  boolean isOpen() {
    return status.equals("PLANNED") || status.equals("PICKED");
  }
}
