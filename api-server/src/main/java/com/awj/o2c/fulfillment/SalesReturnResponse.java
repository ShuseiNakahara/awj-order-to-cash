package com.awj.o2c.fulfillment;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimal;
import com.awj.o2c.common.ResourceType;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record SalesReturnResponse(
    String name,
    String customer,
    String shipment,
    String salesOrder,
    ReturnReason reasonCode,
    SalesReturnStatus state,
    LocalDate requestedDate,
    LocalDate receivedDate,
    String creditMemoInvoice,
    List<Line> lines,
    @JsonUnwrapped Audit audit) {

  public record Line(
      int lineNumber,
      int shipmentLineNumber,
      String product,
      Decimal quantity,
      Disposition disposition) {
    static Line of(SalesReturnDetail l) {
      return new Line(
          l.getLineNumber(),
          l.getShipmentDetail().getLineNumber(),
          ResourceType.PRODUCT.nameOf(l.getShipmentDetail().getProduct().getProductNumber()),
          Decimal.of(l.getQuantity()),
          l.getDisposition());
    }
  }

  static SalesReturnResponse of(SalesReturn r) {
    return new SalesReturnResponse(
        ResourceType.SALES_RETURN.nameOf(r.getReturnNumber()),
        ResourceType.CUSTOMER.nameOf(r.getCustomer().getAccountNumber()),
        ResourceType.SHIPMENT.nameOf(r.getShipment().getShipmentNumber()),
        ResourceType.SALES_ORDER.nameOf(r.getShipment().getSalesOrder().getSalesOrderNumber()),
        r.getReason(),
        r.getStatus(),
        r.getRequestedDate(),
        r.getReceivedDate(),
        ResourceType.INVOICE.nameOf(r.getCreditMemoNumber()),
        r.getLines().stream().map(Line::of).toList(),
        Audit.of(r));
  }
}
