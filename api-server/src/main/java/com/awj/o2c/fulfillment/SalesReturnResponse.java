package com.awj.o2c.fulfillment;

import com.awj.o2c.common.Audit;
import com.awj.o2c.common.Decimals;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.List;

public record SalesReturnResponse(
    String returnNumber,
    String accountNumber,
    String shipmentNumber,
    String salesOrderNumber,
    ReturnReason reasonCode,
    SalesReturnStatus status,
    LocalDate requestedDate,
    LocalDate receivedDate,
    String creditMemoNumber,
    List<Line> lines,
    @JsonUnwrapped Audit audit) {

  public record Line(
      int lineNumber,
      int shipmentLineNumber,
      String productNumber,
      String quantity,
      Disposition disposition) {
    static Line of(SalesReturnDetail l) {
      return new Line(
          l.getLineNumber(),
          l.getShipmentDetail().getLineNumber(),
          l.getShipmentDetail().getProduct().getProductNumber(),
          Decimals.str(l.getQuantity()),
          l.getDisposition());
    }
  }

  static SalesReturnResponse of(SalesReturn r) {
    return new SalesReturnResponse(
        r.getReturnNumber(),
        r.getCustomer().getAccountNumber(),
        r.getShipment().getShipmentNumber(),
        r.getShipment().getSalesOrder().getSalesOrderNumber(),
        r.getReason(),
        r.getStatus(),
        r.getRequestedDate(),
        r.getReceivedDate(),
        r.getCreditMemoNumber(),
        r.getLines().stream().map(Line::of).toList(),
        Audit.of(r));
  }
}
