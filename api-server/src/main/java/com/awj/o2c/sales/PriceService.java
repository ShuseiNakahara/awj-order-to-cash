package com.awj.o2c.sales;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.BusinessCalendar;
import com.awj.o2c.common.Decimals;
import com.awj.o2c.common.EffectivePeriod;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.References;
import com.awj.o2c.common.ResourceType;
import com.awj.o2c.common.Specs;
import com.awj.o2c.production.Product;
import com.awj.o2c.production.ProductRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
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

  private PriceList find(String priceListCode) {
    return references.resource(PriceList.class, priceListCode, "Price list");
  }

  public Page<PriceListResponse> priceLists(PageRequest page) {
    return priceLists.findPageByKey(
        ResourceType.PRICE_LIST,
        Specification.unrestricted(),
        page,
        "priceListCode",
        PriceList::getPriceListCode,
        PriceListResponse::of);
  }

  public PriceListResponse priceList(String priceListCode) {
    return PriceListResponse.of(find(priceListCode));
  }

  /** asOf の日付に有効な価格を、商品番号の順に返す。 */
  public Page<PriceResponse> list(String priceListCode, PageRequest page) {
    LocalDate date = page.asOf() == null ? BusinessCalendar.today() : page.asOf();
    Specification<PriceListItem> effective =
        Specs.<PriceListItem>equal("priceList", find(priceListCode))
            .and(Specs.atMost("startDate", date))
            .and(
                Specs.<PriceListItem, LocalDate>atLeast("endDate", date)
                    .or(Specs.isNull("endDate")));
    return prices.findPageByKey(
        ResourceType.PRICE,
        effective,
        page,
        "product.productNumber",
        i -> i.getProduct().getProductNumber(),
        PriceResponse::of);
  }

  public PriceResponse get(String priceListCode, String productNumber, LocalDate asOf) {
    PriceList priceList = find(priceListCode);
    Product product = references.resource(Product.class, productNumber, "Price");
    return prices
        .findEffective(priceList, product, asOf == null ? BusinessCalendar.today() : asOf)
        .map(PriceResponse::of)
        .orElseThrow(() -> ApiException.notFound("Price", productNumber));
  }

  /** 開始日から新しい価格を適用し、直前の期間をその前日で終了する。 */
  @Transactional
  public List<PriceResponse> revise(String priceListCode, PriceRevisionInput in) {
    PriceList priceList = find(priceListCode);
    String currencyCode = priceList.getCurrency().getCurrencyCode();
    Map<String, Product> byNumber =
        products
            .findByProductNumberIn(
                in.prices().stream().map(PriceService::productNumber).distinct().toList())
            .stream()
            .collect(Collectors.toMap(Product::getProductNumber, Function.identity()));
    Map<Product, PriceListItem> latest =
        prices.findLatest(priceList, byNumber.values()).stream()
            .collect(Collectors.toMap(PriceListItem::getProduct, Function.identity()));
    Map<String, PriceListItem> revised = new TreeMap<>();
    for (PriceRevisionInput.Price item : in.prices()) {
      String productNumber = productNumber(item);
      Product product = byNumber.get(productNumber);
      if (product == null) throw ApiException.unknownReference("product", item.product());
      PriceListItem price =
          EffectivePeriod.succeed(
              latest.get(product),
              in.firstDate(),
              Decimals.price(Decimals.required("unitPrice", item.unitPrice(), currencyCode)),
              "price already exists for " + productNumber,
              () -> new PriceListItem(priceList, product, in.firstDate()));
      latest.put(product, price);
      revised.put(productNumber, price);
    }
    prices.saveAll(revised.values());
    priceList.revised(in.firstDate(), List.copyOf(revised.values()));
    priceLists.saveAndFlush(priceList);
    return revised.values().stream().map(PriceResponse::of).toList();
  }

  private static String productNumber(PriceRevisionInput.Price price) {
    return ResourceType.PRODUCT.idOf(price.product(), "product");
  }
}
