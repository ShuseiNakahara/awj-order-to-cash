package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * Volume discounts and campaigns. Orders pick the best offer themselves, see {@link
 * SalesOrderService}.
 */
@RestController
@RequestMapping("/special-offers")
public class SpecialOfferController {

  public record SpecialOfferInput(
      @NotBlank String specialOfferCode,
      @NotBlank String description,
      @NotBlank String discountPct,
      @NotBlank String type,
      @NotBlank String category,
      @NotNull LocalDate startDate,
      @NotNull LocalDate endDate,
      @Min(0) Integer minQty,
      @Min(0) Integer maxQty,
      @NotEmpty List<@NotBlank String> productNumbers) {}

  public record SpecialOfferProducts(@NotEmpty List<@NotBlank String> productNumbers) {}

  public record SpecialOffer(
      String specialOfferCode,
      String description,
      String discountPct,
      String type,
      String category,
      LocalDate startDate,
      LocalDate endDate,
      int minQty,
      Integer maxQty,
      List<String> productNumbers,
      @JsonUnwrapped Audit audit) {}

  private static final String SELECT =
      """
      SELECT o.special_offer_code, o.description, o.discount_pct, o.type, o.category, o.start_date, o.end_date,
             o.min_qty, o.max_qty,
             ARRAY(SELECT p.product_number FROM sales.special_offer_product sp
                   JOIN production.product p ON p.product_id = sp.product_id
                   WHERE sp.special_offer_id = o.special_offer_id ORDER BY 1) AS products,
             o.created_at, o.created_by, o.updated_at, o.updated_by, o.row_version
      FROM sales.special_offer o
      """;

  private final JdbcClient jdbc;
  private final Idempotency idempotency;
  private final Outbox outbox;

  public SpecialOfferController(JdbcClient jdbc, Idempotency idempotency, Outbox outbox) {
    this.jdbc = jdbc;
    this.idempotency = idempotency;
    this.outbox = outbox;
  }

  private static SpecialOffer row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
    return new SpecialOffer(
        rs.getString(1),
        rs.getString(2),
        Money.str(rs.getBigDecimal(3)),
        rs.getString(4),
        rs.getString(5),
        rs.getObject(6, LocalDate.class),
        rs.getObject(7, LocalDate.class),
        rs.getInt(8),
        (Integer) rs.getObject(9),
        Arrays.asList((String[]) rs.getArray(10).getArray()),
        Audit.from(rs));
  }

  private SpecialOffer load(String code) {
    return jdbc.sql(SELECT + " WHERE o.special_offer_code = :c")
        .param("c", code)
        .query(SpecialOfferController::row)
        .optional()
        .orElseThrow(() -> ApiException.notFound("Special offer", code));
  }

  private void link(String offerCode, List<String> productNumbers) {
    for (String number : productNumbers) {
      // no row: already linked, or unknown product
      int added =
          jdbc.sql(
                  """
                  INSERT INTO sales.special_offer_product (special_offer_id, product_id)
                  SELECT o.special_offer_id, p.product_id FROM sales.special_offer o, production.product p
                  WHERE o.special_offer_code = :o AND p.product_number = :p
                  ON CONFLICT DO NOTHING
                  """)
              .param("o", offerCode)
              .param("p", number)
              .update();
      if (added == 0
          && jdbc.sql("SELECT 1 FROM production.product WHERE product_number = :p")
              .param("p", number)
              .query(Integer.class)
              .optional()
              .isEmpty()) {
        throw ApiException.unprocessable(
            "unknown-reference", "Unknown productNumber '" + number + "'");
      }
    }
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Map<String, Object> list() {
    return Map.of(
        "items",
        jdbc.sql(SELECT + " ORDER BY o.start_date, o.special_offer_code")
            .query(SpecialOfferController::row)
            .list());
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody SpecialOfferInput in) {
    return idempotency.create(
        key,
        "POST",
        "/special-offers",
        in,
        HttpStatus.CREATED,
        () -> {
          jdbc.sql(
                  """
                  INSERT INTO sales.special_offer (special_offer_code, description, discount_pct, type, category,
                                                   start_date, end_date, min_qty, max_qty)
                  VALUES (:code, :descr, :pct, :type, :cat, :s, :e, :min, :max)
                  """)
              .param("code", in.specialOfferCode())
              .param("descr", in.description())
              .param("pct", Money.required("discountPct", in.discountPct()))
              .param("type", in.type())
              .param("cat", in.category())
              .param("s", in.startDate())
              .param("e", in.endDate())
              .param("min", in.minQty() == null ? 0 : in.minQty())
              .param("max", in.maxQty())
              .update();
          link(in.specialOfferCode(), in.productNumbers());
          SpecialOffer o = load(in.specialOfferCode());
          outbox.publish(
              "SpecialOffer", o.specialOfferCode(), "SpecialOfferCreated", o.startDate(), o);
          return new Idempotency.Created<>(o, null, null);
        });
  }

  @PostMapping("/{specialOfferCode}/products")
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasAnyRole('sales.manager','o2c.admin')")
  public ResponseEntity<Object> addProducts(
      @PathVariable String specialOfferCode,
      @RequestHeader("Idempotency-Key") String key,
      @Valid @RequestBody SpecialOfferProducts in) {
    return idempotency.create(
        key,
        "POST",
        "/special-offers/" + specialOfferCode + "/products",
        in,
        HttpStatus.CREATED,
        () -> {
          load(specialOfferCode);
          link(specialOfferCode, in.productNumbers());
          SpecialOffer o = load(specialOfferCode);
          outbox.publish(
              "SpecialOffer",
              specialOfferCode,
              "SpecialOfferProductsAdded",
              BusinessCalendar.today(),
              Outbox.payload(
                  "specialOfferCode", specialOfferCode, "productNumbers", in.productNumbers()));
          return new Idempotency.Created<>(o, null, null);
        });
  }
}
