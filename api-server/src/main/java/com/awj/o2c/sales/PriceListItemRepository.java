package com.awj.o2c.sales;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface PriceListItemRepository
    extends Repository<PriceListItemEntity, PriceListItemEntity.Key> {
  /** 指定日の仕切価格。 */
  @Query(
      """
      select i.unitPrice from PriceListItemEntity i
      where i.priceList.id = :priceListId and i.product.id = :productId
        and i.startDate <= :date and (i.endDate is null or i.endDate >= :date)
      """)
  Optional<BigDecimal> findUnitPrice(long priceListId, long productId, LocalDate date);

  @Query(
      """
      select count(i) > 0 from PriceListItemEntity i
      where i.priceList.id = :priceListId and i.product.id = :productId and i.startDate > :date
      """)
  boolean existsAfter(long priceListId, long productId, LocalDate date);

  /** startDate に有効な以前の期間を、その前日で終了する。 */
  @Modifying
  @Query(
      """
      update PriceListItemEntity i set i.endDate = :lastDate
      where i.priceList.id = :priceListId and i.product.id = :productId
        and i.startDate < :startDate and (i.endDate is null or i.endDate >= :startDate)
      """)
  void endPrevious(long priceListId, long productId, LocalDate startDate, LocalDate lastDate);

  @Query(
      """
      from PriceListItemEntity i join fetch i.product p join fetch i.priceList
      where i.priceList.id = :priceListId and i.startDate = :startDate and p.productNumber in :productNumbers
      order by p.productNumber
      """)
  List<PriceListItemEntity> findRevised(
      long priceListId, LocalDate startDate, Collection<String> productNumbers);

  /** 指定日に有効な価格を、商品番号の順に返す。 */
  @Query(
      """
      from PriceListItemEntity i join fetch i.product p join fetch i.priceList
      where i.priceList.id = :priceListId and i.startDate <= :date and (i.endDate is null or i.endDate >= :date)
        and (:after is null or p.productNumber > :after)
      order by p.productNumber
      """)
  List<PriceListItemEntity> findPage(long priceListId, LocalDate date, String after, Limit limit);
}
