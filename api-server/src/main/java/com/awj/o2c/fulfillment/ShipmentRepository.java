package com.awj.o2c.fulfillment;

import com.awj.o2c.common.PagedRepository;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ShipmentRepository extends PagedRepository<Shipment, Long> {
  Optional<Shipment> findByShipmentNumber(String shipmentNumber);

  /** 出荷の行をロックする。返品できる数量を同時に読まないように、返品の作成の前にロックする。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Shipment> findWithLockByShipmentNumber(String shipmentNumber);

  @Query(value = "SELECT NEXTVAL('fulfillment.shipment_number_seq')", nativeQuery = true)
  long nextNumber();
}
