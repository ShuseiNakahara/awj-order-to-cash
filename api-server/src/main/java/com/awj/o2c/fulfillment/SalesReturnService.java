package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.InvoiceService;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.DataScope;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.DocumentNumbers;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.ResourceType;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SalesReturnService {
  private static final Filter<SalesReturn> FILTER = new Filter<SalesReturn>().updateTime();

  private final SalesReturnRepository returns;
  private final ShipmentRepository shipments;
  private final InvoiceService invoices;
  private final DataScope scope;

  public SalesReturnService(
      SalesReturnRepository returns,
      ShipmentRepository shipments,
      InvoiceService invoices,
      DataScope scope) {
    this.returns = returns;
    this.shipments = shipments;
    this.invoices = invoices;
    this.scope = scope;
  }

  private SalesReturn find(String returnNumber) {
    SalesReturn salesReturn =
        returns
            .findByReturnNumber(returnNumber)
            .orElseThrow(() -> ApiException.notFound("Sales return", returnNumber));
    scope.assertVisible(salesReturn.getCustomer().getTerritory(), "Sales return", returnNumber);
    return salesReturn;
  }

  private SalesReturn find(String returnNumber, int expectedVersion) {
    SalesReturn salesReturn = find(returnNumber);
    ETags.check(expectedVersion, salesReturn, "Sales return");
    return salesReturn;
  }

  public SalesReturnResponse get(String returnNumber) {
    return SalesReturnResponse.of(find(returnNumber));
  }

  public Page<SalesReturnResponse> list(PageRequest page) {
    return returns.findPage(
        ResourceType.SALES_RETURN,
        scope.<SalesReturn>visible("customer.territory").and(FILTER.parse(page.filter())),
        page,
        "returnNumber",
        SalesReturn::getReturnNumber,
        SalesReturnResponse::of);
  }

  @Transactional
  public SalesReturnResponse create(SalesReturnInput in) {
    String shipmentNumber = ResourceType.SHIPMENT.idOf(in.shipment(), "shipment");
    Shipment shipment =
        shipments
            .findWithLockByShipmentNumber(shipmentNumber)
            .orElseThrow(() -> ApiException.unknownReference("shipment", in.shipment()));
    scope.assertVisible(shipment.getSalesOrder().getTerritory(), "Shipment", shipmentNumber);
    if (!shipment.isShipped()) {
      throw ApiException.invalidState("Only shipped goods can be returned");
    }
    if (in.requestedDate().isBefore(shipment.getShipDate())) {
      throw ApiException.unprocessable("dates", "requestedDate is before the ship date");
    }
    SalesReturn salesReturn =
        new SalesReturn(
            DocumentNumbers.format("RT", in.requestedDate(), returns.nextNumber()),
            shipment,
            ReturnReason.valueOf(in.reasonCode()),
            in.requestedDate());
    for (SalesReturnInput.Line line : in.lines()) {
      BigDecimal quantity = Decimals.positive("quantity", line.quantity());
      salesReturn.addLine(
          shipment
              .findLine(line.shipmentLineNumber())
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference",
                      "Unknown shipmentLineNumber " + line.shipmentLineNumber())),
          quantity);
    }
    return SalesReturnResponse.of(returns.saveAndFlush(salesReturn));
  }

  /** 返品を受け取る。都度請求の得意先には、同時に赤伝を発行する。 */
  @Transactional
  public SalesReturnResponse receive(String returnNumber, int expectedVersion, ReceiveInput in) {
    SalesReturn salesReturn = find(returnNumber, expectedVersion);
    salesReturn.receive(
        in.receivedDate(),
        in.disposition() == null ? Disposition.RESTOCK : Disposition.valueOf(in.disposition()));
    if (salesReturn.getCustomer().getPaymentTerm().isPerShipment()) {
      invoices.creditReturn(salesReturn);
    }
    return SalesReturnResponse.of(returns.saveAndFlush(salesReturn));
  }

  @Transactional
  public SalesReturnResponse reject(String returnNumber, int expectedVersion) {
    SalesReturn salesReturn = find(returnNumber, expectedVersion);
    salesReturn.reject();
    return SalesReturnResponse.of(returns.saveAndFlush(salesReturn));
  }
}
