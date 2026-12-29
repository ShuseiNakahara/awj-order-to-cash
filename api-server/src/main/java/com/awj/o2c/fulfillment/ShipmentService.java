package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.InvoiceService;
import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DataScope;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.DocumentNumbers;
import com.awj.o2c.common.ETags;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.finance.FiscalPeriodService;
import com.awj.o2c.production.Location;
import com.awj.o2c.production.ShipMethod;
import com.awj.o2c.sales.Customer;
import com.awj.o2c.sales.SalesOrder;
import com.awj.o2c.sales.SalesOrderRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ShipmentService {
  private static final Filter<Shipment> FILTER = new Filter<Shipment>().updateTime();

  private final ShipmentRepository shipments;
  private final SalesOrderRepository orders;
  private final FiscalPeriodService fiscalPeriods;
  private final InvoiceService invoices;
  private final References references;
  private final DataScope scope;

  public ShipmentService(
      ShipmentRepository shipments,
      SalesOrderRepository orders,
      FiscalPeriodService fiscalPeriods,
      InvoiceService invoices,
      References references,
      DataScope scope) {
    this.shipments = shipments;
    this.orders = orders;
    this.fiscalPeriods = fiscalPeriods;
    this.invoices = invoices;
    this.references = references;
    this.scope = scope;
  }

  private Shipment find(String shipmentNumber) {
    Shipment shipment =
        shipments
            .findByShipmentNumber(shipmentNumber)
            .orElseThrow(() -> ApiException.notFound("Shipment", shipmentNumber));
    scope.assertVisible(shipment.getSalesOrder().getTerritory(), "Shipment", shipmentNumber);
    return shipment;
  }

  private Shipment find(String shipmentNumber, int expectedVersion) {
    Shipment shipment = find(shipmentNumber);
    ETags.check(expectedVersion, shipment, "Shipment");
    return shipment;
  }

  public ShipmentResponse get(String shipmentNumber) {
    return ShipmentResponse.of(find(shipmentNumber));
  }

  public Page<ShipmentResponse> list(PageRequest page) {
    return shipments.findPage(
        ResourceType.SHIPMENT,
        scope.<Shipment>visible("salesOrder.territory").and(FILTER.parse(page.filter())),
        page,
        "shipmentNumber",
        Shipment::getShipmentNumber,
        ShipmentResponse::of);
  }

  @Transactional
  public ShipmentResponse create(ShipmentInput in) {
    String salesOrderNumber = ResourceType.SALES_ORDER.idOf(in.salesOrder(), "salesOrder");
    SalesOrder order =
        orders
            .findWithLockBySalesOrderNumber(salesOrderNumber)
            .orElseThrow(() -> ApiException.unknownReference("salesOrder", in.salesOrder()));
    scope.assertVisible(order.getTerritory(), "Sales order", salesOrderNumber);
    if (!order.isShippable()) {
      throw ApiException.invalidState(
          "Order " + salesOrderNumber + " is " + order.getStatus() + " and cannot be shipped");
    }
    Location location =
        references.byName(Location.class, ResourceType.LOCATION, in.location(), "location");
    Shipment shipment =
        new Shipment(
            DocumentNumbers.format("SH", in.plannedShipDate(), shipments.nextNumber()),
            order,
            location,
            in.plannedShipDate());
    Set<Integer> seen = new HashSet<>();
    for (ShipmentInput.Line line : in.lines()) {
      if (!seen.add(line.orderLineNumber()))
        throw ApiException.badRequest("duplicate orderLineNumber " + line.orderLineNumber());
      BigDecimal quantity = Decimals.positive("quantity", line.quantity());
      shipment.addLine(
          order
              .findLine(line.orderLineNumber())
              .orElseThrow(() ->
                  ApiException.unprocessable(
                      "unknown-reference", "Unknown orderLineNumber " + line.orderLineNumber())),
          quantity);
    }
    return ShipmentResponse.of(shipments.saveAndFlush(shipment));
  }

  /** 出庫を計上する。都度請求の得意先には、同時に請求書を発行する。 */
  @Transactional
  public ShipmentResponse ship(String shipmentNumber, int expectedVersion, ShipInput in) {
    orders.findWithLockByShipmentNumber(shipmentNumber);
    Shipment shipment = find(shipmentNumber, expectedVersion);
    shipment.assertCanShip(in.shipDate());
    LocalDate postingDate = fiscalPeriods.postingDate(in.shipDate());
    Instant shippedAt = BusinessCalendar.instant(in.shipTime(), BusinessCalendar.now());
    shipment.ship(
        in.shipDate(),
        postingDate,
        BusinessCalendar.instant(in.pickTime(), shippedAt),
        shippedAt,
        references.byName(
            ShipMethod.class,
            ResourceType.SHIP_METHOD,
            in.shipMethod() == null ? "shipMethods/CARRIER_A" : in.shipMethod(),
            "shipMethod"),
        in.trackingNumber());
    Customer customer = shipment.getSalesOrder().getCustomer();
    if (customer.getPaymentTerm().isPerShipment()) {
      invoices.invoiceShipment(customer, shipment);
    }
    return ShipmentResponse.of(shipments.saveAndFlush(shipment));
  }

  @Transactional
  public ShipmentResponse deliver(
      String shipmentNumber, int expectedVersion, OffsetDateTime deliveredAt) {
    Shipment shipment = find(shipmentNumber, expectedVersion);
    shipment.deliver(BusinessCalendar.instant(deliveredAt, BusinessCalendar.now()));
    return ShipmentResponse.of(shipments.saveAndFlush(shipment));
  }

  @Transactional
  public ShipmentResponse cancel(String shipmentNumber, int expectedVersion) {
    Shipment shipment = find(shipmentNumber, expectedVersion);
    shipment.cancel();
    return ShipmentResponse.of(shipments.saveAndFlush(shipment));
  }
}
