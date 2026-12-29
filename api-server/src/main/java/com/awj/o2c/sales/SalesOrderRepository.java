package com.awj.o2c.sales;

import com.awj.o2c.billing.Invoice;
import com.awj.o2c.common.PagedRepository;
import jakarta.persistence.LockModeType;
import java.util.List;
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

  /** 請求書に含まれる受注のうち、すべて出荷し、すべての出荷明細を請求したもの。 */
  @Query(
      """
      select o from SalesOrder o
      where o.status = SHIPPED
        and exists (select 1 from InvoiceDetail d where d.invoice = :invoice and d.shipmentDetail.shipment.salesOrder = o)
        and not exists (
          select 1 from ShipmentDetail s where s.shipment.salesOrder = o and s.shipment.status in (SHIPPED, DELIVERED)
            and not exists (select 1 from InvoiceDetail i where i.shipmentDetail = s and i.invoice.status <> VOID))
      """)
  List<SalesOrder> findFullyInvoicedBy(Invoice invoice);

  @Query(value = "SELECT NEXTVAL('sales.sales_order_number_seq')", nativeQuery = true)
  long nextNumber();
}
