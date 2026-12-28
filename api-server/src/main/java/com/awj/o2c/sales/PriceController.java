package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/price-lists/{priceListCode}/prices")
public class PriceController {

  public record Price(
      String productNumber,
      LocalDate startDate,
      LocalDate endDate,
      String unitPrice,
      String currencyCode) {}

  public record RevisionItem(@NotBlank String productNumber, @NotBlank String unitPrice) {}

  public record PriceRevisionInput(
      @NotNull LocalDate startDate, @NotEmpty List<@Valid RevisionItem> items) {}

  private final JdbcClient jdbc;
  private final PriceListItemRepository prices;
  private final Refs refs;
  private final Idempotency idempotency;
  private final Outbox outbox;

  public PriceController(
      JdbcClient jdbc,
      PriceListItemRepository prices,
      Refs refs,
      Idempotency idempotency,
      Outbox outbox) {
    this.jdbc = jdbc;
    this.prices = prices;
    this.refs = refs;
    this.idempotency = idempotency;
    this.outbox = outbox;
  }

  private static Price price(PriceListItemEntity i) {
    return new Price(
        i.product.productNumber(),
        i.startDate,
        i.endDate,
        Money.str(i.unitPrice),
        i.priceList.currencyCode());
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> list(
      @PathVariable String priceListCode,
      @RequestParam(required = false) LocalDate asOf,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    long pl = refs.priceList(priceListCode).getId();
    int lim = Cursor.limit(limit);
    LocalDate d = asOf == null ? BusinessCalendar.today() : asOf;
    List<Price> rows =
        prices.findPage(pl, d, cursor, Limit.of(lim + 1)).stream()
            .map(PriceController::price)
            .toList();
    Map<String, Object> page = new java.util.LinkedHashMap<>();
    page.put("items", rows.size() > lim ? List.copyOf(rows.subList(0, lim)) : rows);
    page.put("nextCursor", rows.size() > lim ? rows.get(lim - 1).productNumber() : null);
    return page;
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> revise(
      @PathVariable String priceListCode,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody PriceRevisionInput in) {
    return idempotency.create(
        key,
        "POST",
        "/price-lists/" + priceListCode + "/prices",
        in,
        HttpStatus.CREATED,
        () -> {
          long pl = refs.priceList(priceListCode).getId();
          for (RevisionItem item : in.items()) {
            long product = refs.product(item.productNumber()).getId();
            if (prices.existsAfter(pl, product, in.startDate())) {
              throw ApiException.unprocessable(
                  "price-history", "A later price already exists for " + item.productNumber());
            }
            prices.endPrevious(pl, product, in.startDate(), in.startDate().minusDays(1));
            jdbc.sql(
                    """
                    INSERT INTO sales.price_list_item (price_list_id, product_id, start_date, unit_price)
                    VALUES (:pl, :p, :d, :price)
                    ON CONFLICT (price_list_id, product_id, start_date) DO UPDATE SET unit_price = EXCLUDED.unit_price
                    """)
                .param("pl", pl)
                .param("p", product)
                .param("d", in.startDate())
                .param("price", Money.required("unitPrice", item.unitPrice()))
                .update();
          }
          List<Price> revised =
              prices
                  .findRevised(
                      pl,
                      in.startDate(),
                      in.items().stream().map(RevisionItem::productNumber).toList())
                  .stream()
                  .map(PriceController::price)
                  .toList();
          outbox.publish(
              "PriceList",
              priceListCode,
              "PricesRevised",
              in.startDate(),
              Outbox.payload(
                  "priceListCode", priceListCode, "startDate", in.startDate(), "items", revised));
          return new Idempotency.Created<>(Map.of("items", revised), null, null);
        });
  }
}
