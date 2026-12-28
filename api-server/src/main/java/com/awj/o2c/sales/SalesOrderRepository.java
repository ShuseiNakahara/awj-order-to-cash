package com.awj.o2c.sales;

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

public interface SalesOrderRepository extends Repository<SalesOrderHeaderEntity, Long> {
  /** 行ロックを取得する。関連は遅延して読み込むため、ロックの対象は受注のヘッダーだけになる。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<SalesOrderHeaderEntity> findForUpdateBySalesOrderNumber(String salesOrderNumber);

  @Query(
      """
      from SalesOrderHeaderEntity o join fetch o.customer join fetch o.billToAddress join fetch o.shipToAddress
      join fetch o.territory join fetch o.priceList left join fetch o.salesPerson sp left join fetch sp.employee
      where o.salesOrderNumber = :salesOrderNumber
      """)
  Optional<SalesOrderHeaderEntity> findBySalesOrderNumber(String salesOrderNumber);

  @Query(
      """
      from SalesOrderDetailEntity l join fetch l.product join fetch l.location join fetch l.specialOffer
      where l.salesOrder.id in :salesOrderIds order by l.salesOrder.id, l.lineNumber
      """)
  List<SalesOrderDetailEntity> findLines(Collection<Long> salesOrderIds);

  @Query(
      "from SalesOrderDetailEntity l where l.salesOrder.id = :salesOrderId and l.lineNumber = :lineNumber")
  Optional<SalesOrderDetailEntity> findLine(long salesOrderId, int lineNumber);

  /** 指定日の消費税率。 */
  @Query(
      """
      select r.taxRate from SalesTaxRateEntity r
      where r.taxCategoryCode = :taxCategoryCode and r.startDate <= :date and (r.endDate is null or r.endDate >= :date)
      """)
  BigDecimal findTaxRate(String taxCategoryCode, LocalDate date);

  @Modifying
  @Query(
      """
      update SalesOrderDetailEntity l set l.cancelledQty = l.orderQty - l.shippedQty, l.lineStatus = 'CANCELLED'
      where l.salesOrder.id = :salesOrderId
      """)
  void cancelLines(long salesOrderId);

  @Query(
      """
      from SalesOrderHeaderEntity o join fetch o.customer c join fetch o.billToAddress join fetch o.shipToAddress
      join fetch o.territory t join fetch o.priceList left join fetch o.salesPerson sp left join fetch sp.employee
      where o.audit.updatedAt >= :since and (o.audit.updatedAt, o.salesOrderNumber) > (:afterAt, :afterKey)
        and (:unrestricted = true or t.id in :territoryIds)
        and (:accountNumber is null or c.accountNumber = :accountNumber)
        and (:status is null or o.status = :status)
        and (cast(:orderDateFrom as LocalDate) is null or o.orderDate >= :orderDateFrom)
        and (cast(:orderDateTo as LocalDate) is null or o.orderDate <= :orderDateTo)
      order by o.audit.updatedAt, o.salesOrderNumber
      """)
  List<SalesOrderHeaderEntity> findPage(
      OffsetDateTime since,
      OffsetDateTime afterAt,
      String afterKey,
      boolean unrestricted,
      Collection<Long> territoryIds,
      String accountNumber,
      String status,
      LocalDate orderDateFrom,
      LocalDate orderDateTo,
      Limit limit);
}
