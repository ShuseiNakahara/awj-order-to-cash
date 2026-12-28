package com.awj.o2c.billing;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface BillingRunRepository extends Repository<BillingRunEntity, Long> {
  Optional<BillingRunEntity> findByRunNumber(String runNumber);

  /** 締日が一致する、締め請求の得意先。 */
  @Query(
      """
      select c.id from CustomerEntity c join c.paymentTerm t
      where t.billingMethod = 'PERIODIC' and least(t.closingDay, :lastDayOfMonth) = :closingDay
      order by c.accountNumber
      """)
  List<Long> findCustomerIds(int closingDay, int lastDayOfMonth);

  @Query(
      """
      select l.id from ShipmentDetailEntity l join l.shipment s
      where s.salesOrder.customer.id = :customerId and s.status in ('SHIPPED', 'DELIVERED')
        and s.postingDate <= :closingDate
        and not exists (select 1 from InvoiceDetailEntity d
                        where d.shipmentDetail.id = l.id and d.invoice.status <> 'VOID')
      """)
  List<Long> findUninvoicedShipmentLines(long customerId, LocalDate closingDate);

  @Query(
      """
      select l.id from SalesReturnDetailEntity l join l.salesReturn r
      where r.customer.id = :customerId and r.status = 'RECEIVED' and r.receivedDate <= :closingDate
        and not exists (select 1 from InvoiceDetailEntity d
                        where d.salesReturnDetail.id = l.id and d.invoice.status <> 'VOID')
      """)
  List<Long> findUncreditedReturnLines(long customerId, LocalDate closingDate);

  @Query(
      """
      select max(i.billingPeriodEnd) from InvoiceHeaderEntity i
      where i.customer.id = :customerId and i.billingRun.id is not null and i.status = 'ISSUED'
      """)
  Optional<LocalDate> findLastPeriodEnd(long customerId);

  @Modifying
  @Query(
      """
      update SalesReturnHeaderEntity r set r.status = 'CLOSED'
      where r.status = 'RECEIVED' and exists (
          select 1 from SalesReturnDetailEntity l where l.salesReturn.id = r.id and l.id in :returnLineIds)
      """)
  void closeReturns(Collection<Long> returnLineIds);

  @Modifying
  @Query(
      """
      update BillingRunEntity r set r.status = 'COMPLETED', r.invoiceCount = :invoiceCount,
          r.completedAt = function('clock_timestamp')
      where r.id = :billingRunId
      """)
  void complete(long billingRunId, int invoiceCount);
}
