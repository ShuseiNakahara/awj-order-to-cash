package com.awj.o2c.sales;

import com.awj.o2c.production.Product;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SpecialOfferRepository extends JpaRepository<SpecialOffer, Long> {
  Optional<SpecialOffer> findBySpecialOfferCode(String specialOfferCode);

  /** 商品、日付、数量 (いずれも両端を含む) が条件を満たす特売を、割引率の大きい順に返す。 すべての商品は NO_DISCOUNT に属するため、該当する特売は必ず 1 件以上ある。 */
  @Query(
      """
      select o from SpecialOffer o join o.products p
      where p.product = :product and :date between o.startDate and o.endDate
        and cast(o.minQty as BigDecimal) <= :quantity
        and (o.maxQty is null or cast(o.maxQty as BigDecimal) >= :quantity)
      order by o.discountPct desc, o.id
      """)
  List<SpecialOffer> findApplicable(
      Product product, LocalDate date, BigDecimal quantity, Limit limit);
}
