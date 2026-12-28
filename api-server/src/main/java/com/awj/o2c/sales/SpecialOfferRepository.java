package com.awj.o2c.sales;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface SpecialOfferRepository extends Repository<SpecialOfferEntity, Long> {
  @Query(
      """
      from SpecialOfferEntity o left join fetch o.products l left join fetch l.product p
      where o.specialOfferCode = :specialOfferCode order by p.productNumber
      """)
  Optional<SpecialOfferEntity> findWithProducts(String specialOfferCode);

  @Query("from SpecialOfferEntity o where o.specialOfferCode = 'NO_DISCOUNT'")
  SpecialOfferEntity findNoDiscount();

  /**
   * 商品、日付、数量 (いずれも両端を含む) が条件を満たす特売を、割引率の大きい順に返す。 すべての商品は NO_DISCOUNT に属するため、該当する特売は必ず 1 件以上ある。
   * 交渉で決めた価格に、特売の割引は重ねない。
   */
  @Query(
      """
      select o from SpecialOfferProductEntity l join l.specialOffer o
      where l.product.id = :productId and :date between o.startDate and o.endDate
        and o.minQty <= cast(:quantity as BigDecimal)
        and (o.maxQty is null or o.maxQty >= cast(:quantity as BigDecimal))
        and (o.specialOfferCode = 'NO_DISCOUNT' or :negotiated = false)
      order by o.discountPct desc, o.id
      """)
  List<SpecialOfferEntity> findApplicable(
      long productId, LocalDate date, BigDecimal quantity, boolean negotiated, Limit limit);

  @Query(
      """
      from SpecialOfferEntity o left join fetch o.products l left join fetch l.product p
      order by o.startDate, o.specialOfferCode, p.productNumber
      """)
  List<SpecialOfferEntity> findAllWithProducts();
}
