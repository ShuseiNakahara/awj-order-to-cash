package com.awj.o2c.fulfillment;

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

public interface ShipmentRepository extends Repository<ShipmentHeaderEntity, Long> {
  /** 行ロックを取得する。 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<ShipmentHeaderEntity> findForUpdateByShipmentNumber(String shipmentNumber);

  @Query(
      """
      from ShipmentHeaderEntity s join fetch s.salesOrder o join fetch o.customer join fetch s.location
      left join fetch s.shipMethod where s.shipmentNumber = :shipmentNumber
      """)
  Optional<ShipmentHeaderEntity> findByShipmentNumber(String shipmentNumber);

  @Query(
      """
      from ShipmentDetailEntity l join fetch l.salesOrderDetail join fetch l.product
      where l.shipment.id in :shipmentIds order by l.shipment.id, l.lineNumber
      """)
  List<ShipmentDetailEntity> findLines(Collection<Long> shipmentIds);

  @Query(
      "from ShipmentDetailEntity l where l.shipment.id = :shipmentId and l.lineNumber = :lineNumber")
  Optional<ShipmentDetailEntity> findLine(long shipmentId, int lineNumber);

  /** 出荷を予定しているが、まだ出荷していない数量。 */
  @Query(
      """
      select coalesce(sum(l.quantity), 0bd) from ShipmentDetailEntity l
      where l.salesOrderDetail.id = :salesOrderDetailId and l.shipment.status in ('PLANNED', 'PICKED')
      """)
  BigDecimal sumPlannedQty(long salesOrderDetailId);

  /** 標準原価を、出荷日時点の値に更新する。履歴がない場合は現在の値を残す。 */
  @Modifying
  @Query(
      """
      update ShipmentDetailEntity l set l.standardCost = coalesce(
          (select h.standardCost from ProductCostHistoryEntity h
           where h.product.id = l.product.id and h.startDate <= :shipDate
             and (h.endDate is null or h.endDate >= :shipDate)),
          l.standardCost)
      where l.shipment.id = :shipmentId
      """)
  void updateStandardCosts(long shipmentId, LocalDate shipDate);

  /** 受注の、出荷していない出荷指示を取り消す。 */
  @Modifying
  @Query(
      """
      update ShipmentHeaderEntity s set s.status = 'CANCELLED'
      where s.salesOrder.id = :salesOrderId and s.status in ('PLANNED', 'PICKED')
      """)
  void cancelOpen(long salesOrderId);

  @Query(
      """
      from ShipmentHeaderEntity s join fetch s.salesOrder o join fetch o.customer join fetch s.location
      left join fetch s.shipMethod
      where s.audit.updatedAt >= :since and (s.audit.updatedAt, s.shipmentNumber) > (:afterAt, :afterKey)
        and (:unrestricted = true or o.territory.id in :territoryIds)
      order by s.audit.updatedAt, s.shipmentNumber
      """)
  List<ShipmentHeaderEntity> findPage(
      OffsetDateTime since,
      OffsetDateTime afterAt,
      String afterKey,
      boolean unrestricted,
      Collection<Long> territoryIds,
      Limit limit);
}
