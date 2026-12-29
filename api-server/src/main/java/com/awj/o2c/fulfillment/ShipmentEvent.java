package com.awj.o2c.fulfillment;

import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.DomainEvent;
import java.time.LocalDate;

/** 出荷のイベント。内容は出荷の表現と同じである。 */
interface ShipmentEvent extends DomainEvent {
  Shipment shipment();

  @Override
  default String aggregateType() {
    return "Shipment";
  }

  @Override
  default String aggregateId() {
    return shipment().getShipmentNumber();
  }

  @Override
  default Object payload() {
    return ShipmentResponse.of(shipment());
  }

  record ShipmentPlanned(Shipment shipment) implements ShipmentEvent {
    @Override
    public LocalDate businessDate() {
      return shipment.getPlannedShipDate();
    }
  }

  record ShipmentShipped(Shipment shipment) implements ShipmentEvent {
    @Override
    public LocalDate businessDate() {
      return shipment.getShipDate();
    }
  }

  record ShipmentDelivered(Shipment shipment) implements ShipmentEvent {
    @Override
    public LocalDate businessDate() {
      return LocalDate.ofInstant(shipment.getDeliveredAt(), BusinessCalendar.ZONE);
    }
  }

  record ShipmentCancelled(Shipment shipment) implements ShipmentEvent {
    @Override
    public LocalDate businessDate() {
      return null;
    }
  }
}
