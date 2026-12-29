package com.awj.o2c.fulfillment;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimals;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ShipmentResponse(
    String shipmentNumber,
    String salesOrderNumber,
    String accountNumber,
    String locationCode,
    ShipmentStatus status,
    LocalDate plannedShipDate,
    LocalDate shipDate,
    LocalDate postingDate,
    String shipMethodCode,
    String trackingNumber,
    Instant pickedAt,
    Instant shippedAt,
    Instant deliveredAt,
    String invoiceNumber,
    List<Line> lines,
    @JsonUnwrapped Audit audit) {

  public record Line(int lineNumber, int orderLineNumber, String productNumber, String quantity) {
    static Line of(ShipmentDetail l) {
      return new Line(
          l.getLineNumber(),
          l.getSalesOrderDetail().getLineNumber(),
          l.getProduct().getProductNumber(),
          Decimals.str(l.getQuantity()));
    }
  }

  static ShipmentResponse of(Shipment s) {
    return new ShipmentResponse(
        s.getShipmentNumber(),
        s.getSalesOrder().getSalesOrderNumber(),
        s.getSalesOrder().getCustomer().getAccountNumber(),
        s.getLocation().getLocationCode(),
        s.getStatus(),
        s.getPlannedShipDate(),
        s.getShipDate(),
        s.getPostingDate(),
        s.getShipMethod() == null ? null : s.getShipMethod().getShipMethodCode(),
        s.getTrackingNumber(),
        s.getPickedAt(),
        s.getShippedAt(),
        s.getDeliveredAt(),
        s.getInvoiceNumber(),
        s.getLines().stream().map(Line::of).toList(),
        Audit.of(s));
  }
}
