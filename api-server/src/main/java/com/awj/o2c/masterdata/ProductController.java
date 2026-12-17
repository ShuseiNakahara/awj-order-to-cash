package com.awj.o2c.masterdata;

import com.awj.o2c.common.*;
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

    public record ProductInput(@NotBlank String sku, @Pattern(regexp = "[0-9]{13}") String janCode,
                               @NotBlank String name, @NotBlank String nameEn, @NotBlank String subcategoryCode,
                               @Pattern(regexp = "ROAD|MOUNTAIN|TOURING|STANDARD") String productLine,
                               String color, String size, String weightKg, @NotBlank String uomCode,
                               @NotBlank @Pattern(regexp = "STANDARD|REDUCED") String taxCategoryCode,
                               @NotBlank String listPriceJpy, @NotBlank String standardCostJpy,
                               @NotNull LocalDate sellStartDate) {}

    public record ProductPatch(String name, String listPriceJpy, String standardCostJpy, LocalDate costEffectiveFrom,
                               LocalDate sellEndDate, LocalDate discontinuedDate) {}

    public record Product(String sku, String janCode, String name, String nameEn, String categoryCode,
                          String subcategoryCode, String productLine, String color, String size, String weightKg,
                          String uomCode, String taxCategoryCode, String listPriceJpy, String standardCostJpy,
                          LocalDate sellStartDate, LocalDate sellEndDate, LocalDate discontinuedDate,
                          @JsonUnwrapped Audit audit) {}

    private static final String SELECT = """
        SELECT p.sku, p.jan_code, p.name, p.name_en, c.category_code, s.subcategory_code, p.product_line, p.color,
               p.size, p.weight_kg, p.uom_code, p.tax_category_code, p.list_price_jpy, p.standard_cost_jpy,
               p.sell_start_date, p.sell_end_date, p.discontinued_date,
               p.created_at, p.created_by, p.updated_at, p.updated_by, p.row_version
        FROM mdm.product p
        JOIN mdm.product_subcategory s ON s.product_subcategory_id = p.product_subcategory_id
        JOIN mdm.product_category c ON c.product_category_id = s.product_category_id
        """;

    private final JdbcClient jdbc;
    private final Tx tx;
    private final Refs refs;
    private final Idempotency idempotency;
    private final Outbox outbox;

    public ProductController(JdbcClient jdbc, Tx tx, Refs refs, Idempotency idempotency, Outbox outbox) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.refs = refs;
        this.idempotency = idempotency;
        this.outbox = outbox;
    }

    private static Product row(ResultSet rs) throws SQLException {
        return new Product(rs.getString("sku"), rs.getString("jan_code"), rs.getString("name"), rs.getString("name_en"),
            rs.getString("category_code"), rs.getString("subcategory_code"), rs.getString("product_line"),
            rs.getString("color"), rs.getString("size"), Money.str(rs.getBigDecimal("weight_kg")), rs.getString("uom_code"),
            rs.getString("tax_category_code"), Money.str(rs.getBigDecimal("list_price_jpy")),
            Money.str(rs.getBigDecimal("standard_cost_jpy")), rs.getObject("sell_start_date", LocalDate.class),
            rs.getObject("sell_end_date", LocalDate.class), rs.getObject("discontinued_date", LocalDate.class), Audit.from(rs));
    }

    private Product load(String sku) {
        return jdbc.sql(SELECT + " WHERE p.sku = :sku").param("sku", sku).query((rs, i) -> row(rs)).optional()
            .orElseThrow(() -> ApiException.notFound("Product", sku));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SCOPE_masterdata.read')")
    public Page<Product> list(@RequestParam(required = false) OffsetDateTime updatedSince,
                              @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        int lim = Cursor.limit(limit);
        Cursor c = Cursor.decode(cursor);
        List<Product> rows = jdbc.sql(SELECT + """
                WHERE (CAST(:since AS timestamptz) IS NULL OR p.updated_at >= CAST(:since AS timestamptz))
                  AND (CAST(:cAt AS timestamptz) IS NULL OR (p.updated_at, p.sku) > (CAST(:cAt AS timestamptz), CAST(:cKey AS text)))
                ORDER BY p.updated_at, p.sku LIMIT :lim
                """)
            .param("since", updatedSince).param("cAt", c == null ? null : c.updatedAt())
            .param("cKey", c == null ? null : c.key()).param("lim", lim + 1)
            .query((rs, i) -> row(rs)).list();
        return Page.of(rows, lim, p -> p.audit().updatedAt(), Product::sku);
    }

    @GetMapping("/{sku}")
    @PreAuthorize("hasAuthority('SCOPE_masterdata.read')")
    public ResponseEntity<Product> get(@PathVariable String sku) {
        Product p = load(sku);
        return ResponseEntity.ok().eTag(ETags.of(p.audit().rowVersion())).body(p);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('SCOPE_masterdata.write') and hasRole('o2c.admin')")
    public ResponseEntity<Object> create(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ProductInput in) {
        return idempotency.create(key, "POST", "/products", in, HttpStatus.CREATED, () -> {
            BigDecimal cost = Money.required("standardCostJpy", in.standardCostJpy());
            long id = jdbc.sql("""
                    INSERT INTO mdm.product (sku, jan_code, name, name_en, product_subcategory_id, product_line, color, size,
                        weight_kg, uom_code, tax_category_code, list_price_jpy, standard_cost_jpy, sell_start_date)
                    VALUES (:sku, :jan, :name, :nameEn, :sub, :line, :color, :size, :w, :uom, :tax, :lp, :cost, :start)
                    RETURNING product_id
                    """)
                .param("sku", in.sku()).param("jan", in.janCode()).param("name", in.name()).param("nameEn", in.nameEn())
                .param("sub", refs.subcategory(in.subcategoryCode())).param("line", in.productLine())
                .param("color", in.color()).param("size", in.size()).param("w", Money.parse("weightKg", in.weightKg()))
                .param("uom", in.uomCode()).param("tax", in.taxCategoryCode())
                .param("lp", Money.required("listPriceJpy", in.listPriceJpy())).param("cost", cost)
                .param("start", in.sellStartDate())
                .query(Long.class).single();
            jdbc.sql("INSERT INTO mdm.product_cost_history (product_id, valid_from, standard_cost_jpy) VALUES (:id, :d, :c)")
                .param("id", id).param("d", in.sellStartDate()).param("c", cost).update();
            Product p = load(in.sku());
            outbox.publish("Product", p.sku(), "ProductCreated", p.sellStartDate(), p);
            return new Idempotency.Created<>(p, "/api/v1/products/" + p.sku(), (long) p.audit().rowVersion());
        });
    }

    @PatchMapping(path = "/{sku}", consumes = {"application/merge-patch+json", "application/json"})
    @PreAuthorize("hasAuthority('SCOPE_masterdata.write') and hasRole('o2c.admin')")
    public ResponseEntity<Product> patch(@PathVariable String sku, @RequestHeader("If-Match") String ifMatch,
                                         @RequestBody ProductPatch patch) {
        int expected = ETags.parseIfMatch(ifMatch);
        BigDecimal cost = Money.parse("standardCostJpy", patch.standardCostJpy());
        if (cost != null && patch.costEffectiveFrom() == null) {
            throw ApiException.badRequest("costEffectiveFrom is required with standardCostJpy");
        }
        Product p = tx.run(() -> {
            Product before = load(sku);
            ETags.check(expected, before.audit().rowVersion(), "Product");
            jdbc.sql("""
                    UPDATE mdm.product SET name = COALESCE(:name, name), list_price_jpy = COALESCE(:lp, list_price_jpy),
                        standard_cost_jpy = COALESCE(:cost, standard_cost_jpy),
                        sell_end_date = COALESCE(:end, sell_end_date),
                        discontinued_date = COALESCE(:disc, discontinued_date)
                    WHERE sku = :sku
                    """)
                .param("name", patch.name()).param("lp", Money.parse("listPriceJpy", patch.listPriceJpy()))
                .param("cost", cost).param("end", patch.sellEndDate()).param("disc", patch.discontinuedDate())
                .param("sku", sku).update();
            if (cost != null) {
                jdbc.sql("""
                        UPDATE mdm.product_cost_history h SET valid_to = :d
                        FROM mdm.product p WHERE p.product_id = h.product_id AND p.sku = :sku
                          AND h.valid_to IS NULL AND h.valid_from < :d
                        """).param("d", patch.costEffectiveFrom()).param("sku", sku).update();
                jdbc.sql("""
                        INSERT INTO mdm.product_cost_history (product_id, valid_from, standard_cost_jpy)
                        SELECT product_id, :d, :c FROM mdm.product WHERE sku = :sku
                        ON CONFLICT (product_id, valid_from) DO UPDATE SET standard_cost_jpy = EXCLUDED.standard_cost_jpy
                        """).param("d", patch.costEffectiveFrom()).param("c", cost).param("sku", sku).update();
            }
            Product after = load(sku);
            outbox.publish("Product", sku, "ProductUpdated", BusinessCalendar.today(), after);
            return after;
        });
        return ResponseEntity.ok().eTag(ETags.of(p.audit().rowVersion())).body(p);
    }
}
