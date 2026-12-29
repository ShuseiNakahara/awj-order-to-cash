package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.common.AggregateRoot;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.person.Address;
import com.awj.o2c.production.Location;
import com.awj.o2c.production.ShipMethod;
import com.awj.o2c.sales.SalesOrder;
import com.awj.o2c.sales.SalesOrderDetail;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.hibernate.annotations.NaturalId;

/** 出荷。出荷日の売上原価と計上日を持つ。 */
@Entity
@Table(schema = "fulfillment", name = "shipment_header")
public class Shipment extends AggregateRoot {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "shipment")
  @SequenceGenerator(
      name = "shipment",
      schema = "fulfillment",
      sequenceName = "shipment_header_shipment_id_seq",
      allocationSize = 50)
  @Column(name = "shipment_id")
  private Long id;

  @NaturalId private String shipmentNumber;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "sales_order_id")
  private SalesOrder salesOrder;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "location_id")
  private Location location;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ship_to_address_id")
  private Address shipToAddress;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ship_method_id")
  private ShipMethod shipMethod;

  private String trackingNumber;

  @Enumerated(EnumType.STRING)
  private ShipmentStatus status = ShipmentStatus.PLANNED;

  private LocalDate plannedShipDate;
  private LocalDate shipDate;
  private LocalDate postingDate;
  private Instant pickedAt;
  private Instant shippedAt;
  private Instant deliveredAt;

  @OneToMany(mappedBy = "shipment", cascade = CascadeType.PERSIST)
  @OrderBy("lineNumber")
  private List<ShipmentDetail> lines = new ArrayList<>();

  protected Shipment() {}

  public Shipment(
      String shipmentNumber, SalesOrder salesOrder, Location location, LocalDate plannedShipDate) {
    this.shipmentNumber = shipmentNumber;
    this.salesOrder = salesOrder;
    this.location = location;
    this.shipToAddress = salesOrder.getShipToAddress();
    this.plannedShipDate = plannedShipDate;
    raise(new ShipmentEvent.ShipmentPlanned(this));
  }

  /** 受注明細の一部または全部を、この出荷に割り当てる。 */
  public void addLine(SalesOrderDetail orderLine, BigDecimal quantity) {
    BigDecimal remaining = orderLine.getUnplannedQty();
    if (quantity.compareTo(remaining) > 0) {
      throw ApiException.unprocessable(
          "over-shipment",
          "Line "
              + orderLine.getLineNumber()
              + ": quantity "
              + quantity.toPlainString()
              + " exceeds open quantity "
              + remaining.stripTrailingZeros().toPlainString());
    }
    lines.add(new ShipmentDetail(this, lines.size() + 1, orderLine, quantity));
  }

  /**
   * 出庫を計上し、受注の明細とステータスに反映する。
   *
   * @param postingDate 計上日。出荷日の会計期間が締められている場合は、出荷日と異なる
   */
  public void ship(
      LocalDate shipDate,
      LocalDate postingDate,
      Instant pickedAt,
      Instant shippedAt,
      ShipMethod shipMethod,
      String trackingNumber) {
    if (pickedAt.isAfter(shippedAt))
      throw ApiException.unprocessable("dates", "pickedAt is after shippedAt");
    status = ShipmentStatus.SHIPPED;
    this.shipDate = shipDate;
    this.postingDate = postingDate;
    if (this.pickedAt == null) this.pickedAt = pickedAt;
    this.shippedAt = shippedAt;
    this.shipMethod = shipMethod;
    this.trackingNumber = trackingNumber;
    lines.forEach(ShipmentDetail::ship);
    salesOrder.shipped();
    raise(new ShipmentEvent.ShipmentShipped(this));
  }

  /** 出荷を始められる状態であることを確認する。 */
  void assertCanShip(LocalDate date) {
    assertOpen();
    if (!salesOrder.isShippable()) {
      throw ApiException.invalidState(
          "Order is " + salesOrder.getStatus() + "; goods issue is blocked");
    }
    if (date.isBefore(salesOrder.getOrderDate()))
      throw ApiException.unprocessable("dates", "shipDate is before orderDate");
  }

  public void deliver(Instant at) {
    if (status != ShipmentStatus.SHIPPED) throw ApiException.invalidState("Shipment is " + status);
    if (at.isBefore(shippedAt))
      throw ApiException.unprocessable("dates", "deliveredAt is before shippedAt");
    status = ShipmentStatus.DELIVERED;
    deliveredAt = at;
    raise(new ShipmentEvent.ShipmentDelivered(this));
  }

  public void cancel() {
    assertOpen();
    status = ShipmentStatus.CANCELLED;
    raise(new ShipmentEvent.ShipmentCancelled(this));
  }

  /** 受注の取消に伴って取り消す。受注のイベントが取消を表すため、出荷のイベントは発行しない。 */
  public void cancelWithOrder() {
    status = ShipmentStatus.CANCELLED;
  }

  private void assertOpen() {
    if (!isOpen()) throw ApiException.invalidState("Shipment is " + status);
  }

  /** まだ出荷していない。 */
  public boolean isOpen() {
    return status == ShipmentStatus.PLANNED || status == ShipmentStatus.PICKED;
  }

  public boolean isShipped() {
    return status == ShipmentStatus.SHIPPED || status == ShipmentStatus.DELIVERED;
  }

  public boolean isInvoiced() {
    return lines.stream().allMatch(l -> l.getInvoice().isPresent());
  }

  /** 請求書の番号。まだ請求していない場合は null を返す。 */
  public String getInvoiceNumber() {
    return lines.stream()
        .flatMap(l -> l.getInvoice().stream())
        .map(Invoice::getInvoiceNumber)
        .min(Comparator.naturalOrder())
        .orElse(null);
  }

  public Optional<ShipmentDetail> findLine(int lineNumber) {
    return lines.stream().filter(l -> l.getLineNumber() == lineNumber).findFirst();
  }

  public Long getId() {
    return id;
  }

  public String getShipmentNumber() {
    return shipmentNumber;
  }

  public SalesOrder getSalesOrder() {
    return salesOrder;
  }

  public Location getLocation() {
    return location;
  }

  public ShipMethod getShipMethod() {
    return shipMethod;
  }

  public String getTrackingNumber() {
    return trackingNumber;
  }

  public ShipmentStatus getStatus() {
    return status;
  }

  public LocalDate getPlannedShipDate() {
    return plannedShipDate;
  }

  public LocalDate getShipDate() {
    return shipDate;
  }

  public LocalDate getPostingDate() {
    return postingDate;
  }

  public Instant getPickedAt() {
    return pickedAt;
  }

  public Instant getShippedAt() {
    return shippedAt;
  }

  public Instant getDeliveredAt() {
    return deliveredAt;
  }

  public List<ShipmentDetail> getLines() {
    return lines;
  }

  public Address getShipToAddress() {
    return shipToAddress;
  }
}
