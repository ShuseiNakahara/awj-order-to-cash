package com.awj.o2c.production;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/products")
public class ProductController {

  /** Created on first use; colours and sizes of one model share it. */
  public record ProductModel(
      @NotBlank String productModelCode, @NotBlank String name, @NotBlank String nameEn) {}

  public record ProductInput(
      @NotBlank String productNumber,
      @Pattern(regexp = "[0-9]{13}") String janCode,
      @NotBlank String name,
      @NotBlank String nameEn,
      @NotBlank String subcategoryCode,
      @Valid ProductModel productModel,
      @Pattern(regexp = "[RMTS]") String productLine,
      @JsonProperty("class") @Pattern(regexp = "[HML]") String productClass,
      @Pattern(regexp = "[WMU]") String style,
      String color,
      String size,
      String sizeUnitMeasureCode,
      String weight,
      String weightUnitMeasureCode,
      @NotBlank String unitMeasureCode,
      @NotBlank @Pattern(regexp = "STANDARD|REDUCED") String taxCategoryCode,
      @NotBlank String listPrice,
      @NotBlank String standardCost,
      @NotNull LocalDate sellStartDate) {}

  public record ProductPatch(
      String name,
      String listPrice,
      String standardCost,
      LocalDate effectiveDate,
      LocalDate sellEndDate,
      LocalDate discontinuedDate) {}

  public record Product(
      String productNumber,
      String janCode,
      String name,
      String nameEn,
      String categoryCode,
      String subcategoryCode,
      String productModelCode,
      String productLine,
      @JsonProperty("class") String productClass,
      String style,
      String color,
      String size,
      String sizeUnitMeasureCode,
      String weight,
      String weightUnitMeasureCode,
      String unitMeasureCode,
      String taxCategoryCode,
      String listPrice,
      String standardCost,
      LocalDate sellStartDate,
      LocalDate sellEndDate,
      LocalDate discontinuedDate,
      @JsonUnwrapped Audit audit) {}

  private static final String SELECT =
      """
      SELECT p.product_number, p.jan_code, p.name, p.name_en, c.category_code, s.subcategory_code, m.product_model_code,
             p.product_line, p.class, p.style, p.color, p.size, p.size_unit_measure_code, p.weight, p.weight_unit_measure_code, p.unit_measure_code, p.tax_category_code, p.list_price, p.standard_cost,
             p.sell_start_date, p.sell_end_date, p.discontinued_date,
             p.created_at, p.created_by, p.updated_at, p.updated_by, p.row_version
      FROM production.product p
      JOIN production.product_subcategory s ON s.product_subcategory_id = p.product_subcategory_id
      JOIN production.product_category c ON c.product_category_id = s.product_category_id
      LEFT JOIN production.product_model m ON m.product_model_id = p.product_model_id
      """;

  private final JdbcClient jdbc;
  private final Tx tx;
  private final Refs refs;
  private final Idempotency idempotency;
  private final Outbox outbox;

  public ProductController(
      JdbcClient jdbc, Tx tx, Refs refs, Idempotency idempotency, Outbox outbox) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.refs = refs;
    this.idempotency = idempotency;
    this.outbox = outbox;
  }

  private static Product row(ResultSet rs) throws SQLException {
    return new Product(
        rs.getString("product_number"),
        rs.getString("jan_code"),
        rs.getString("name"),
        rs.getString("name_en"),
        rs.getString("category_code"),
        rs.getString("subcategory_code"),
        rs.getString("product_model_code"),
        rs.getString("product_line"),
        rs.getString("class"),
        rs.getString("style"),
        rs.getString("color"),
        rs.getString("size"),
        rs.getString("size_unit_measure_code"),
        Money.str(rs.getBigDecimal("weight")),
        rs.getString("weight_unit_measure_code"),
        rs.getString("unit_measure_code"),
        rs.getString("tax_category_code"),
        Money.str(rs.getBigDecimal("list_price")),
        Money.str(rs.getBigDecimal("standard_cost")),
        rs.getObject("sell_start_date", LocalDate.class),
        rs.getObject("sell_end_date", LocalDate.class),
        rs.getObject("discontinued_date", LocalDate.class),
        Audit.from(rs));
  }

  private Product load(String productNumber) {
    return jdbc.sql(SELECT + " WHERE p.product_number = :productNumber")
        .param("productNumber", productNumber)
        .query((rs, i) -> row(rs))
        .optional()
        .orElseThrow(() -> ApiException.notFound("Product", productNumber));
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public Page<Product> list(
      @RequestParam(required = false) OffsetDateTime updatedSince,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    int lim = Cursor.limit(limit);
    Cursor c = Cursor.decode(cursor);
    List<Product> rows =
        jdbc.sql(
                SELECT
                    + "WHERE"
                    + Cursor.where("p", "product_number")
                    + """
                    ORDER BY p.updated_at, p.product_number LIMIT :lim
                    """)
            .params(Cursor.params(updatedSince, c))
            .param("lim", lim + 1)
            .query((rs, i) -> row(rs))
            .list();
    return Page.of(rows, lim, p -> p.audit().updatedAt(), Product::productNumber);
  }

  @GetMapping("/{productNumber}")
  @PreAuthorize("hasAuthority('SCOPE_products.read')")
  public ResponseEntity<Product> get(@PathVariable String productNumber) {
    Product p = load(productNumber);
    return ResponseEntity.ok().eTag(ETags.of(p.audit().rowVersion())).body(p);
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasRole('o2c.admin')")
  public ResponseEntity<Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ProductInput in) {
    return idempotency.create(
        key,
        "POST",
        "/products",
        in,
        HttpStatus.CREATED,
        () -> {
          BigDecimal cost = Money.required("standardCost", in.standardCost());
          BigDecimal listPrice = Money.required("listPrice", in.listPrice());
          Long model = in.productModel() == null ? null : model(in.productModel());
          long id =
              jdbc.sql(
                      """
                      INSERT INTO production.product (product_number, jan_code, name, name_en, product_subcategory_id, product_model_id,
                          product_line, class, style, color, size, size_unit_measure_code, weight, weight_unit_measure_code,
                          unit_measure_code, tax_category_code, list_price, standard_cost, sell_start_date)
                      VALUES (:number, :jan, :name, :nameEn, :sub, :model, :line, :class, :style, :color, :size, :sizeUnit, :w, :wUnit,
                          :uom, :tax, :lp, :cost, :start)
                      RETURNING product_id
                      """)
                  .param("number", in.productNumber())
                  .param("jan", in.janCode())
                  .param("name", in.name())
                  .param("nameEn", in.nameEn())
                  .param("sub", refs.subcategory(in.subcategoryCode()))
                  .param("model", model)
                  .param("line", in.productLine())
                  .param("class", in.productClass())
                  .param("style", in.style())
                  .param("color", in.color())
                  .param("size", in.size())
                  .param("sizeUnit", in.sizeUnitMeasureCode())
                  .param("w", Money.parse("weight", in.weight()))
                  .param("wUnit", in.weightUnitMeasureCode())
                  .param("uom", in.unitMeasureCode())
                  .param("tax", in.taxCategoryCode())
                  .param("lp", listPrice)
                  .param("cost", cost)
                  .param("start", in.sellStartDate())
                  .query(Long.class)
                  .single();
          recordHistory("product_cost_history", "standard_cost", id, in.sellStartDate(), cost);
          recordHistory(
              "product_list_price_history", "list_price", id, in.sellStartDate(), listPrice);
          jdbc.sql(
                  """
                  INSERT INTO sales.special_offer_product (special_offer_id, product_id)
                  SELECT special_offer_id, :id FROM sales.special_offer WHERE special_offer_code = 'NO_DISCOUNT'
                  """)
              .param("id", id)
              .update();
          Product p = load(in.productNumber());
          outbox.publish("Product", p.productNumber(), "ProductCreated", p.sellStartDate(), p);
          return new Idempotency.Created<>(
              p, "/api/v1/products/" + p.productNumber(), (long) p.audit().rowVersion());
        });
  }

  @PatchMapping(
      path = "/{productNumber}",
      consumes = {"application/merge-patch+json", "application/json"})
  @PreAuthorize("hasAuthority('SCOPE_products.write') and hasRole('o2c.admin')")
  public ResponseEntity<Product> patch(
      @PathVariable String productNumber,
      @RequestHeader("If-Match") String ifMatch,
      @RequestBody ProductPatch patch) {
    int expected = ETags.parseIfMatch(ifMatch);
    BigDecimal cost = Money.parse("standardCost", patch.standardCost());
    BigDecimal listPrice = Money.parse("listPrice", patch.listPrice());
    if ((cost != null || listPrice != null) && patch.effectiveDate() == null) {
      throw ApiException.badRequest("effectiveDate is required with standardCost or listPrice");
    }
    Product p =
        tx.run(() -> {
          Product before = load(productNumber);
          ETags.check(expected, before.audit().rowVersion(), "Product");
          long id =
              jdbc.sql(
                      """
                      UPDATE production.product SET name = COALESCE(:name, name), list_price = COALESCE(:lp, list_price),
                          standard_cost = COALESCE(:cost, standard_cost),
                          sell_end_date = COALESCE(:end, sell_end_date),
                          discontinued_date = COALESCE(:disc, discontinued_date)
                      WHERE product_number = :number AND row_version = :v
                      RETURNING product_id
                      """)
                  .param("name", patch.name())
                  .param("lp", listPrice)
                  .param("cost", cost)
                  .param("end", patch.sellEndDate())
                  .param("disc", patch.discontinuedDate())
                  .param("number", productNumber)
                  .param("v", expected)
                  .query(Long.class)
                  .optional()
                  .orElseThrow(
                      () -> ApiException.preconditionFailed("Product was modified concurrently"));
          if (cost != null)
            recordHistory("product_cost_history", "standard_cost", id, patch.effectiveDate(), cost);
          if (listPrice != null)
            recordHistory(
                "product_list_price_history", "list_price", id, patch.effectiveDate(), listPrice);
          Product after = load(productNumber);
          outbox.publish(
              "Product", productNumber, "ProductUpdated", BusinessCalendar.today(), after);
          return after;
        });
    return ResponseEntity.ok().eTag(ETags.of(p.audit().rowVersion())).body(p);
  }

  private long model(ProductModel m) {
    jdbc.sql(
            """
            INSERT INTO production.product_model (product_model_code, name, name_en) VALUES (:c, :n, :ne)
            ON CONFLICT (product_model_code) DO NOTHING
            """)
        .param("c", m.productModelCode())
        .param("n", m.name())
        .param("ne", m.nameEn())
        .update();
    return jdbc.sql(
            "SELECT product_model_id FROM production.product_model WHERE product_model_code = :c")
        .param("c", m.productModelCode())
        .query(Long.class)
        .single();
  }

  /**
   * Starts a new open-ended period and ends the previous one the day before. Table and column are
   * constants of this class.
   */
  private void recordHistory(
      String table, String column, long productId, LocalDate from, BigDecimal value) {
    boolean later =
        jdbc.sql(
                "SELECT EXISTS (SELECT 1 FROM production."
                    + table
                    + " WHERE product_id = :p AND start_date > :d)")
            .param("p", productId)
            .param("d", from)
            .query(Boolean.class)
            .single();
    if (later)
      throw ApiException.unprocessable("price-history", "A later value already exists in " + table);
    jdbc.sql(
            "UPDATE production."
                + table
                + " "
                + """
                 SET end_date = CAST(:d AS date) - 1 WHERE product_id = :p AND end_date IS NULL AND start_date < :d
                """)
        .param("d", from)
        .param("p", productId)
        .update();
    jdbc.sql(
            "INSERT INTO production."
                + table
                + " (product_id, start_date, "
                + column
                + ") VALUES (:p, :d, :v)"
                + " ON CONFLICT (product_id, start_date) DO UPDATE SET "
                + column
                + " = EXCLUDED."
                + column)
        .param("p", productId)
        .param("d", from)
        .param("v", value)
        .update();
  }
}
