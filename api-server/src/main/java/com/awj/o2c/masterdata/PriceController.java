package com.awj.o2c.masterdata;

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

    public record Price(String sku, LocalDate validFrom, LocalDate validTo, String unitPrice, String currencyCode) {}

    public record RevisionItem(@NotBlank String sku, @NotBlank String unitPrice) {}

    public record PriceRevisionInput(@NotNull LocalDate validFrom, @NotEmpty List<@Valid RevisionItem> items) {}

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
    @PreAuthorize("hasAuthority('SCOPE_masterdata.read')")
    public Map<String, Object> list(@PathVariable String priceListCode, @RequestParam(required = false) LocalDate asOf,
                                    @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        long pl = refs.priceList(priceListCode);
        int lim = Cursor.limit(limit);
        LocalDate d = asOf == null ? BusinessCalendar.today() : asOf;
        List<Price> rows = jdbc.sql("""
                SELECT p.sku, i.valid_from, i.valid_to, i.unit_price, l.currency_code
                FROM mdm.price_list_item i
                JOIN mdm.product p ON p.product_id = i.product_id
                JOIN mdm.price_list l ON l.price_list_id = i.price_list_id
                WHERE i.price_list_id = :pl AND i.valid_from <= :d AND (i.valid_to IS NULL OR i.valid_to > :d)
                  AND (CAST(:after AS text) IS NULL OR p.sku > CAST(:after AS text))
                ORDER BY p.sku LIMIT :lim
                """)
            .param("pl", pl).param("d", d).param("after", cursor).param("lim", lim + 1)
            .query((rs, i) -> new Price(rs.getString(1), rs.getObject(2, LocalDate.class), rs.getObject(3, LocalDate.class),
                Money.str(rs.getBigDecimal(4)), rs.getString(5)))
            .list();
        Map<String, Object> page = new java.util.LinkedHashMap<>();
        page.put("items", rows.size() > lim ? List.copyOf(rows.subList(0, lim)) : rows);
        page.put("nextCursor", rows.size() > lim ? rows.get(lim - 1).sku() : null);
        return page;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('SCOPE_masterdata.write') and hasAnyRole('sales.manager','o2c.admin')")
    public ResponseEntity<Object> revise(@PathVariable String priceListCode, @RequestHeader("Idempotency-Key") String key,
                                         @Valid @RequestBody PriceRevisionInput in) {
        return idempotency.create(key, "POST", "/price-lists/" + priceListCode + "/prices", in, HttpStatus.CREATED, () -> {
            long pl = refs.priceList(priceListCode);
            for (RevisionItem item : in.items()) {
                long product = jdbc.sql("SELECT product_id FROM mdm.product WHERE sku = :sku").param("sku", item.sku())
                    .query(Long.class).optional()
                    .orElseThrow(() -> ApiException.unprocessable("unknown-reference", "Unknown sku '" + item.sku() + "'"));
                int later = jdbc.sql("""
                        SELECT count(*) FROM mdm.price_list_item
                        WHERE price_list_id = :pl AND product_id = :p AND valid_from > :d
                        """).param("pl", pl).param("p", product).param("d", in.validFrom()).query(Integer.class).single();
                if (later > 0) {
                    throw ApiException.unprocessable("price-history", "A later price already exists for " + item.sku());
                }
                jdbc.sql("""
                        UPDATE mdm.price_list_item SET valid_to = :d
                        WHERE price_list_id = :pl AND product_id = :p AND valid_from < :d AND (valid_to IS NULL OR valid_to > :d)
                        """).param("pl", pl).param("p", product).param("d", in.validFrom()).update();
                jdbc.sql("""
                        INSERT INTO mdm.price_list_item (price_list_id, product_id, valid_from, unit_price)
                        VALUES (:pl, :p, :d, :price)
                        ON CONFLICT (price_list_id, product_id, valid_from) DO UPDATE SET unit_price = EXCLUDED.unit_price
                        """).param("pl", pl).param("p", product).param("d", in.validFrom())
                    .param("price", Money.required("unitPrice", item.unitPrice())).update();
            }
            List<Price> prices = jdbc.sql("""
                    SELECT p.sku, i.valid_from, i.valid_to, i.unit_price, l.currency_code
                    FROM mdm.price_list_item i JOIN mdm.product p USING (product_id) JOIN mdm.price_list l USING (price_list_id)
                    WHERE i.price_list_id = :pl AND i.valid_from = :d AND p.sku = ANY(:skus) ORDER BY p.sku
                    """).param("pl", pl).param("d", in.validFrom())
                .param("skus", in.items().stream().map(RevisionItem::sku).toArray(String[]::new))
                .query((rs, i) -> new Price(rs.getString(1), rs.getObject(2, LocalDate.class), rs.getObject(3, LocalDate.class),
                    Money.str(rs.getBigDecimal(4)), rs.getString(5)))
                .list();
            outbox.publish("PriceList", priceListCode, "PricesRevised", in.validFrom(),
                Outbox.payload("priceListCode", priceListCode, "validFrom", in.validFrom(), "items", prices));
            return new Idempotency.Created<>(Map.of("items", prices), null, null);
        });
    }
}
