package com.awj.o2c.billing;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface InvoiceRepository extends Repository<InvoiceHeaderEntity, Long> {
  @Query(
      """
      select new com.awj.o2c.billing.InvoiceNumberOf(s.shipment.id, min(i.invoiceNumber))
      from InvoiceDetailEntity d join d.invoice i join d.shipmentDetail s
      where s.shipment.id in :shipmentIds and i.status <> 'VOID' group by s.shipment.id
      """)
  List<InvoiceNumberOf> findNumbersByShipment(Collection<Long> shipmentIds);

  @Query(
      """
      select new com.awj.o2c.billing.InvoiceNumberOf(r.salesReturn.id, min(i.invoiceNumber))
      from InvoiceDetailEntity d join d.invoice i join d.salesReturnDetail r
      where r.salesReturn.id in :salesReturnIds and i.status <> 'VOID' group by r.salesReturn.id
      """)
  List<InvoiceNumberOf> findNumbersBySalesReturn(Collection<Long> salesReturnIds);
}
