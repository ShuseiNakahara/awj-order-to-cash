package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
  private final Refs refs;
  private final Idempotency idempotency;
  private final Outbox outbox;

  public PriceController(JdbcClient jdbc, Refs refs, Idempotency idempotency, Outbox outbox) {
    this.jdbc = jdbc;
    this.refs = refs;
    this.idempotency = idempotency;
    this.outbox = outbox;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> list(
      @PathVariable String priceListCode,
      @RequestParam(required = false) LocalDate asOf,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    long pl = refs.priceList(priceListCode);
    int lim = Cursor.limit(limit);
    LocalDate d = asOf == null ? BusinessCalendar.today() : asOf;
    List<Price> rows =
        jdbc.sql(
                """
                SELECT p.product_number, i.start_date, i.end_date, i.unit_price, l.currency_code
                FROM sales.price_list_item i
                JOIN production.product p ON p.product_id = i.product_id
                JOIN sales.price_list l ON l.price_list_id = i.price_list_id
                WHERE i.price_list_id = :pl AND i.start_date <= :d AND (i.end_date IS NULL OR i.end_date >= :d)
                  AND (CAST(:after AS text) IS NULL OR p.product_number > CAST(:after AS text))
                ORDER BY p.product_number LIMIT :lim
                """)
            .param("pl", pl)
            .param("d", d)
            .param("after", cursor)
            .param("lim", lim + 1)
            .query((rs, i) ->
                new Price(
                    rs.getString(1),
                    rs.getObject(2, LocalDate.class),
                    rs.getObject(3, LocalDate.class),
                    Money.str(rs.getBigDecimal(4)),
                    rs.getString(5)))
            .list();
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
          long pl = refs.priceList(priceListCode);
          for (RevisionItem item : in.items()) {
            long product =
                jdbc.sql(
                        "SELECT product_id FROM production.product WHERE product_number = :productNumber")
                    .param("productNumber", item.productNumber())
                    .query(Long.class)
                    .optional()
                    .orElseThrow(() ->
                        ApiException.unprocessable(
                            "unknown-reference",
                            "Unknown productNumber '" + item.productNumber() + "'"));
            int later =
                jdbc.sql(
                        """
                        SELECT count(*) FROM sales.price_list_item
                        WHERE price_list_id = :pl AND product_id = :p AND start_date > :d
                        """)
                    .param("pl", pl)
                    .param("p", product)
                    .param("d", in.startDate())
                    .query(Integer.class)
                    .single();
            if (later > 0) {
              throw ApiException.unprocessable(
                  "price-history", "A later price already exists for " + item.productNumber());
            }
            jdbc.sql(
                    """
                    UPDATE sales.price_list_item SET end_date = CAST(:d AS date) - 1
                    WHERE price_list_id = :pl AND product_id = :p AND start_date < :d AND (end_date IS NULL OR end_date >= :d)
                    """)
                .param("pl", pl)
                .param("p", product)
                .param("d", in.startDate())
                .update();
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
          List<Price> prices =
              jdbc.sql(
                      """
                      SELECT p.product_number, i.start_date, i.end_date, i.unit_price, l.currency_code
                      FROM sales.price_list_item i JOIN production.product p USING (product_id) JOIN sales.price_list l USING (price_list_id)
                      WHERE i.price_list_id = :pl AND i.start_date = :d AND p.product_number = ANY(:numbers) ORDER BY p.product_number
                      """)
                  .param("pl", pl)
                  .param("d", in.startDate())
                  .param(
                      "numbers",
                      in.items().stream().map(RevisionItem::productNumber).toArray(String[]::new))
                  .query((rs, i) ->
                      new Price(
                          rs.getString(1),
                          rs.getObject(2, LocalDate.class),
                          rs.getObject(3, LocalDate.class),
                          Money.str(rs.getBigDecimal(4)),
                          rs.getString(5)))
                  .list();
          outbox.publish(
              "PriceList",
              priceListCode,
              "PricesRevised",
              in.startDate(),
              Outbox.payload(
                  "priceListCode", priceListCode, "startDate", in.startDate(), "items", prices));
          return new Idempotency.Created<>(Map.of("items", prices), null, null);
        });
  }
}
