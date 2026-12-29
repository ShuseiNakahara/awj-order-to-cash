package com.awj.o2c.fulfillment;

import com.awj.o2c.sales.Customer;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface ShipmentDetailRepository extends Repository<ShipmentDetail, Long> {
  /** 計上日が締日以前で、まだ請求していない出荷明細。請求に必要な関連も、同時に読み込む。 */
  @Query(
      """
      select d from ShipmentDetail d join fetch d.shipment s join fetch d.salesOrderDetail join fetch d.product
      where s.salesOrder.customer = :customer and s.status in (SHIPPED, DELIVERED) and s.postingDate <= :closingDate
        and not exists (select 1 from InvoiceDetail i where i.shipmentDetail = d and i.invoice.status <> VOID)
      """)
  List<ShipmentDetail> findUninvoiced(Customer customer, LocalDate closingDate);
}
