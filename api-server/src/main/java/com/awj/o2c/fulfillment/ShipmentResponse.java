package com.awj.o2c.fulfillment;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.ResourceType;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ShipmentResponse(
    String name,
    String salesOrder,
    String customer,
    String location,
    ShipmentStatus state,
    LocalDate plannedShipDate,
    LocalDate shipDate,
    LocalDate postingDate,
    String shipMethod,
    String trackingNumber,
    Instant pickTime,
    Instant shipTime,
    Instant deliverTime,
    String invoice,
    List<Line> lines,
    @JsonUnwrapped Audit audit) {

  public record Line(int lineNumber, int orderLineNumber, String product, Decimal quantity) {
    static Line of(ShipmentDetail l) {
      return new Line(
          l.getLineNumber(),
          l.getSalesOrderDetail().getLineNumber(),
          ResourceType.PRODUCT.nameOf(l.getProduct().getProductNumber()),
          Decimal.of(l.getQuantity()));
    }
  }

  static ShipmentResponse of(Shipment s) {
    return new ShipmentResponse(
        ResourceType.SHIPMENT.nameOf(s.getShipmentNumber()),
        ResourceType.SALES_ORDER.nameOf(s.getSalesOrder().getSalesOrderNumber()),
        ResourceType.CUSTOMER.nameOf(s.getSalesOrder().getCustomer().getAccountNumber()),
        ResourceType.LOCATION.nameOf(s.getLocation().getLocationCode()),
        s.getStatus(),
        s.getPlannedShipDate(),
        s.getShipDate(),
        s.getPostingDate(),
        s.getShipMethod() == null
            ? null
            : ResourceType.SHIP_METHOD.nameOf(s.getShipMethod().getShipMethodCode()),
        s.getTrackingNumber(),
        s.getPickedAt(),
        s.getShippedAt(),
        s.getDeliveredAt(),
        ResourceType.INVOICE.nameOf(s.getInvoiceNumber()),
        s.getLines().stream().map(Line::of).toList(),
        Audit.of(s));
  }
}
