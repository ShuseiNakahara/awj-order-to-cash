package com.awj.o2c.sales;

import com.awj.o2c.production.Product;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface PriceListItemRepository
    extends JpaRepository<PriceListItem, PriceListItem.Key>,
        JpaSpecificationExecutor<PriceListItem> {
  @Query(
      """
      from PriceListItem i where i.priceList = :priceList and i.product = :product
        and i.startDate <= :date and (i.endDate is null or i.endDate >= :date)
      """)
  Optional<PriceListItem> findEffective(PriceList priceList, Product product, LocalDate date);

  /** 商品ごとの、最新の期間の価格。 */
  @Query(
      """
      from PriceListItem i where i.priceList = :priceList and i.product in :products
        and i.startDate = (select max(l.startDate) from PriceListItem l
                           where l.priceList = i.priceList and l.product = i.product)
      """)
  List<PriceListItem> findLatest(PriceList priceList, Collection<Product> products);
}
