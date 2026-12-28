package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.persistence.EntityManager;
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

/** 数量値引きとキャンペーン。最も有利な特売は受注の側で選択する ({@link SalesOrderService} を参照)。 */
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
  private final EntityManager em;
  private final Tx tx;
  private final Refs refs;
  private final SpecialOfferRepository specialOffers;
  private final Idempotency idempotency;
  private final Outbox outbox;

  public SpecialOfferController(
      JdbcClient jdbc,
      EntityManager em,
      Tx tx,
      Refs refs,
      SpecialOfferRepository specialOffers,
      Idempotency idempotency,
      Outbox outbox) {
    this.jdbc = jdbc;
    this.em = em;
    this.tx = tx;
    this.refs = refs;
    this.specialOffers = specialOffers;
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

  private static SpecialOffer specialOffer(SpecialOfferEntity o) {
    return new SpecialOffer(
        o.specialOfferCode,
        o.description,
        Money.str(o.discountPct),
        o.type,
        o.category,
        o.startDate,
        o.endDate,
        o.minQty,
        o.maxQty,
        o.products.stream().map(l -> l.product().productNumber()).toList(),
        o.audit());
  }

  private SpecialOfferEntity load(String code) {
    tx.sync();
    return specialOffers
        .findWithProducts(code)
        .orElseThrow(() -> ApiException.notFound("Special offer", code));
  }

  /** 登録済みの商品は無視する。 */
  private void link(long specialOfferId, List<String> productNumbers) {
    for (String number : productNumbers) {
      jdbc.sql(
              """
              INSERT INTO sales.special_offer_product (special_offer_id, product_id) VALUES (:o, :p)
              ON CONFLICT DO NOTHING
              """)
          .param("o", specialOfferId)
          .param("p", refs.product(number).getId())
          .update();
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
          SpecialOfferEntity created = new SpecialOfferEntity();
          created.specialOfferCode = in.specialOfferCode();
          created.description = in.description();
          created.discountPct = Money.required("discountPct", in.discountPct());
          created.type = in.type();
          created.category = in.category();
          created.startDate = in.startDate();
          created.endDate = in.endDate();
          created.minQty = in.minQty() == null ? 0 : in.minQty();
          created.maxQty = in.maxQty();
          em.persist(created);
          em.flush();
          link(created.id, in.productNumbers());
          SpecialOffer o = specialOffer(load(in.specialOfferCode()));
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
          link(load(specialOfferCode).id, in.productNumbers());
          SpecialOffer o = specialOffer(load(specialOfferCode));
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
