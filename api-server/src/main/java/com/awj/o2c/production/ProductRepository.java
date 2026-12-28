package com.awj.o2c.production;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface ProductRepository extends Repository<ProductEntity, Long> {
  @Query(
      """
      from ProductEntity p join fetch p.productSubcategory s join fetch s.productCategory left join fetch p.productModel
      where p.productNumber = :productNumber
      """)
  Optional<ProductEntity> findByProductNumber(String productNumber);

  @Query("from ProductModelEntity m where m.productModelCode = :productModelCode")
  ProductModelEntity findModel(String productModelCode);

  /** 指定された項目だけを、版数が一致する場合に更新する。変更がなくても版数を進める。 */
  @Modifying
  @Query(
      """
      update ProductEntity p set
          p.name = coalesce(:name, p.name),
          p.listPrice = coalesce(:listPrice, p.listPrice),
          p.standardCost = coalesce(:standardCost, p.standardCost),
          p.sellEndDate = coalesce(:sellEndDate, p.sellEndDate),
          p.discontinuedDate = coalesce(:discontinuedDate, p.discontinuedDate)
      where p.productNumber = :productNumber and p.audit.rowVersion = :version
      """)
  int patch(
      String productNumber,
      int version,
      String name,
      BigDecimal listPrice,
      BigDecimal standardCost,
      LocalDate sellEndDate,
      LocalDate discontinuedDate);

  /** 指定日の標準原価。 */
  @Query(
      """
      select h.standardCost from ProductCostHistoryEntity h
      where h.product.id = :productId and h.startDate <= :date and (h.endDate is null or h.endDate >= :date)
      """)
  Optional<BigDecimal> findStandardCost(long productId, LocalDate date);

  @Query(
      """
      from ProductEntity p join fetch p.productSubcategory s join fetch s.productCategory left join fetch p.productModel
      where p.audit.updatedAt >= :since and (p.audit.updatedAt, p.productNumber) > (:afterAt, :afterKey)
      order by p.audit.updatedAt, p.productNumber
      """)
  List<ProductEntity> findPage(
      OffsetDateTime since, OffsetDateTime afterAt, String afterKey, Limit limit);
}
