package com.awj.o2c.billing;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface InvoiceRepository extends Repository<InvoiceHeaderEntity, Long> {
  /** 行ロックを取得する。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<InvoiceHeaderEntity> findForUpdateByInvoiceNumber(String invoiceNumber);

  @Query(
      """
      from InvoiceHeaderEntity i join fetch i.customer left join fetch i.billingRun left join fetch i.originalInvoice
      where i.invoiceNumber = :invoiceNumber
      """)
  Optional<InvoiceHeaderEntity> findByInvoiceNumber(String invoiceNumber);

  @Query(
      "from InvoiceTaxSummaryEntity t where t.invoice.id in :invoiceIds order by t.invoice.id, t.taxCategoryCode, t.taxRate")
  List<InvoiceTaxSummaryEntity> findTaxSummaries(Collection<Long> invoiceIds);

  @Query(
      """
      from InvoiceDetailEntity d left join fetch d.shipmentDetail sd left join fetch sd.shipment
      left join fetch d.salesReturnDetail rd left join fetch rd.salesReturn left join fetch d.product
      where d.invoice.id in :invoiceIds order by d.invoice.id, d.lineNumber
      """)
  List<InvoiceDetailEntity> findLines(Collection<Long> invoiceIds);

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

  /** 返品された出荷明細を請求した請求書。複数ある場合は最新のもの。 */
  @Query(
      """
      select max(i.id) from InvoiceDetailEntity d join d.invoice i
      join SalesReturnDetailEntity r on r.shipmentDetail.id = d.shipmentDetail.id
      where r.salesReturn.id = :salesReturnId and i.status = 'ISSUED' and i.invoiceType = 'INVOICE'
      """)
  Optional<Long> findOriginalInvoiceId(long salesReturnId);

  /** 締め請求の、発行済みの請求書を新しい順に返す。 */
  @Query(
      """
      from InvoiceHeaderEntity i
      where i.customer.id = :customerId and i.invoiceType = 'INVOICE' and i.billingRun.id is not null
        and i.status = 'ISSUED' order by i.billingPeriodEnd desc
      """)
  List<InvoiceHeaderEntity> findPeriodicInvoices(long customerId, Limit limit);

  /** 期間内 (from は含まず、to は含む) に請求書へ消し込んだ入金額。PostgreSQL が null の型を推論できないため、from に cast を付ける。 */
  @Query(
      """
      select coalesce(sum(a.appliedAmount), 0bd) from ReceiptApplicationEntity a
      where a.invoice.customer.id = :customerId and a.applicationType = 'INVOICE'
        and (cast(:from as LocalDate) is null or a.appliedDate > :from) and a.appliedDate <= :to
      """)
  BigDecimal sumReceived(long customerId, LocalDate from, LocalDate to);

  /** 発行日時には、監査列と同じくデータベースの時計を使用する。 */
  @Modifying
  @Query(
      """
      update InvoiceHeaderEntity i set i.subTotal = :subTotal, i.taxAmt = :taxAmt, i.totalDue = :totalDue,
          i.previousBilledAmount = :previousBilled, i.receivedAmount = :received,
          i.carriedForwardAmount = :carriedForward,
          i.status = 'ISSUED', i.issuedAt = function('clock_timestamp')
      where i.id = :invoiceId
      """)
  void issue(
      long invoiceId,
      BigDecimal subTotal,
      BigDecimal taxAmt,
      BigDecimal totalDue,
      BigDecimal previousBilled,
      BigDecimal received,
      BigDecimal carriedForward);

  /** SHIPPED の受注のうち、すべての出荷明細が請求済みのものを CLOSED にする。 */
  @Modifying
  @Query(
      """
      update SalesOrderHeaderEntity o set o.status = 'CLOSED'
      where o.customer.id = :customerId and o.status = 'SHIPPED' and not exists (
          select 1 from ShipmentDetailEntity l
          where l.shipment.salesOrder.id = o.id and l.shipment.status in ('SHIPPED', 'DELIVERED')
            and not exists (select 1 from InvoiceDetailEntity d
                            where d.shipmentDetail.id = l.id and d.invoice.status <> 'VOID'))
      """)
  void closeFullyInvoicedOrders(long customerId);

  /** 消し込まれていない残高。赤伝では負の値になる。 */
  @Query(
      """
      select i.totalDue - coalesce((select sum(a.appliedAmount) from ReceiptApplicationEntity a
                                    where a.invoice.id = i.id), 0bd)
      from InvoiceHeaderEntity i where i.id = :invoiceId
      """)
  BigDecimal findOpenAmount(long invoiceId);

  @Query(
      """
      from InvoiceHeaderEntity i join fetch i.customer c left join fetch i.billingRun left join fetch i.originalInvoice
      where i.audit.updatedAt >= :since and (i.audit.updatedAt, i.invoiceNumber) > (:afterAt, :afterKey)
        and (:unrestricted = true or c.territory.id in :territoryIds)
        and (:accountNumber is null or c.accountNumber = :accountNumber)
      order by i.audit.updatedAt, i.invoiceNumber
      """)
  List<InvoiceHeaderEntity> findPage(
      OffsetDateTime since,
      OffsetDateTime afterAt,
      String afterKey,
      boolean unrestricted,
      Collection<Long> territoryIds,
      String accountNumber,
      Limit limit);
}
