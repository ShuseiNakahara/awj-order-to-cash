package com.awj.o2c.sales;

import com.awj.o2c.common.PagedRepository;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface SalesOrderRepository extends PagedRepository<SalesOrder, Long> {
  Optional<SalesOrder> findBySalesOrderNumber(String salesOrderNumber);

  /** 受注の行をロックする。出荷指示の作成、出荷、受注の取消は、受注残の数量を同時に読まないように、最初に受注をロックする。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<SalesOrder> findWithLockBySalesOrderNumber(String salesOrderNumber);

  /** 出荷の受注をロックする。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select o from SalesOrder o where o = (select s.salesOrder from Shipment s where s.shipmentNumber = :shipmentNumber)")
  Optional<SalesOrder> findWithLockByShipmentNumber(String shipmentNumber);

  @Query(value = "SELECT NEXTVAL('sales.sales_order_number_seq')", nativeQuery = true)
  long nextNumber();
}
