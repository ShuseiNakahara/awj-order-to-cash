package com.awj.o2c.fulfillment;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface SalesReturnRepository extends Repository<SalesReturnHeaderEntity, Long> {
  /** 行ロックを取得する。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<SalesReturnHeaderEntity> findForUpdateByReturnNumber(String returnNumber);

  @Query(
      """
      from SalesReturnHeaderEntity r join fetch r.customer join fetch r.shipment s join fetch s.salesOrder
      where r.returnNumber = :returnNumber
      """)
  Optional<SalesReturnHeaderEntity> findByReturnNumber(String returnNumber);

  @Query(
      """
      from SalesReturnDetailEntity l join fetch l.shipmentDetail s join fetch s.product
      where l.salesReturn.id in :salesReturnIds order by l.salesReturn.id, l.lineNumber
      """)
  List<SalesReturnDetailEntity> findLines(Collection<Long> salesReturnIds);

  /** 却下したものを除く、返品の数量。 */
  @Query(
      """
      select coalesce(sum(l.quantity), 0bd) from SalesReturnDetailEntity l
      where l.shipmentDetail.id = :shipmentDetailId and l.salesReturn.status <> 'REJECTED'
      """)
  BigDecimal sumReturnedQty(long shipmentDetailId);

  @Modifying
  @Query(
      "update SalesReturnDetailEntity l set l.disposition = :disposition where l.salesReturn.id = :salesReturnId")
  void setDisposition(long salesReturnId, String disposition);

  @Query(
      """
      from SalesReturnHeaderEntity r join fetch r.customer c join fetch r.shipment s join fetch s.salesOrder
      where r.audit.updatedAt >= :since and (r.audit.updatedAt, r.returnNumber) > (:afterAt, :afterKey)
        and (:unrestricted = true or c.territory.id in :territoryIds)
      order by r.audit.updatedAt, r.returnNumber
      """)
  List<SalesReturnHeaderEntity> findPage(
      OffsetDateTime since,
      OffsetDateTime afterAt,
      String afterKey,
      boolean unrestricted,
      Collection<Long> territoryIds,
      Limit limit);
}
