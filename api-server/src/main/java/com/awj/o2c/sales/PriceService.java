package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.EffectivePeriod;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.Specs;
import com.awj.o2c.production.Product;
import com.awj.o2c.production.ProductRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PriceService {
  private final PriceListRepository priceLists;
  private final PriceListItemRepository prices;
  private final ProductRepository products;
  private final References references;

  public PriceService(
      PriceListRepository priceLists,
      PriceListItemRepository prices,
      ProductRepository products,
      References references) {
    this.priceLists = priceLists;
    this.prices = prices;
    this.products = products;
    this.references = references;
  }

  private PriceList priceList(String code) {
    return references.byKey(PriceList.class, code, "priceListCode");
  }

  /** 指定日に有効な価格を、商品番号の順に返す。 */
  public Page<PriceResponse> list(
      String priceListCode, LocalDate asOf, String cursor, Integer limitParam) {
    PriceList priceList = priceList(priceListCode);
    int limit = PageRequest.limit(limitParam);
    LocalDate date = asOf == null ? BusinessCalendar.today() : asOf;
    Specification<PriceListItem> effective =
        Specs.<PriceListItem>equal("priceList", priceList)
            .and(Specs.atMost("startDate", date))
            .and(
                Specs.<PriceListItem, LocalDate>atLeast("endDate", date)
                    .or(Specs.isNull("endDate")))
            .and(Specs.after("product.productNumber", cursor));
    return Page.byKey(
        prices.findBy(
            effective,
            q ->
                q.sortBy(Sort.by("product.productNumber"))
                    .limit(limit)
                    .scroll(ScrollPosition.offset())),
        PriceResponse::of,
        i -> i.getProduct().getProductNumber());
  }

  /** 開始日から新しい価格を適用し、直前の期間をその前日で終了する。 */
  @Transactional
  public List<PriceResponse> revise(String priceListCode, PriceRevisionInput in) {
    PriceList priceList = priceList(priceListCode);
    Map<String, Product> byNumber =
        products
            .findByProductNumberIn(
                in.items().stream().map(PriceRevisionInput.Item::productNumber).distinct().toList())
            .stream()
            .collect(Collectors.toMap(Product::getProductNumber, Function.identity()));
    Map<Product, PriceListItem> latest =
        prices.findLatest(priceList, byNumber.values()).stream()
            .collect(Collectors.toMap(PriceListItem::getProduct, Function.identity()));
    Map<String, PriceListItem> revised = new TreeMap<>();
    for (PriceRevisionInput.Item item : in.items()) {
      Product product = byNumber.get(item.productNumber());
      if (product == null)
        throw ApiException.unknownReference("productNumber", item.productNumber());
      PriceListItem price =
          EffectivePeriod.succeed(
              latest.get(product),
              in.startDate(),
              Decimals.price(Decimals.required("unitPrice", item.unitPrice())),
              "price already exists for " + item.productNumber(),
              () -> new PriceListItem(priceList, product, in.startDate()));
      latest.put(product, price);
      revised.put(item.productNumber(), price);
    }
    prices.saveAll(revised.values());
    priceList.revised(in.startDate(), List.copyOf(revised.values()));
    priceLists.saveAndFlush(priceList);
    return revised.values().stream().map(PriceResponse::of).toList();
  }
}
