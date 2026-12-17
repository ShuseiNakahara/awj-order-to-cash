package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class SalesOrderService {

    public record LineInput(@NotBlank String sku, @NotBlank String quantity, String warehouseCode, String unitPrice,
                            String discountRate, LocalDate requestedDeliveryDate) {}

    public record SalesOrderInput(@NotBlank String customerCode, String billToSiteCode, String shipToSiteCode,
                                  @NotBlank @Pattern(regexp = "EDI|WEB|SALES_REP|EMAIL_FAX") String orderChannel,
                                  String customerPoNumber, @NotNull LocalDate orderDate, LocalDate requestedDeliveryDate,
                                  String note, @NotEmpty List<@Valid LineInput> lines) {}

    public record Line(int lineNumber, String sku, String warehouseCode, String quantityOrdered, String quantityShipped,
                       String quantityCancelled, String unitListPrice, String unitPrice, String discountRate,
                       String lineAmount, String taxCategoryCode, String taxRate, String lineStatus) {}

    public record SalesOrder(String orderNumber, String customerCode, String billToSiteCode, String shipToSiteCode,
                             String territoryCode, String salesRepCode, String priceListCode, String paymentTermCode,
                             String currencyCode, String exchangeRateToJpy, String orderChannel, String customerPoNumber,
                             LocalDate orderDate, LocalDate requestedDeliveryDate, String status, String cancelReasonCode,
                             String subtotalAmount, String taxAmount, String totalAmount, List<Line> lines,
                             @JsonUnwrapped Audit audit) {}

    record Header(long id, long customerId, long territoryId, String customerCode, String status, int rowVersion,
                  String createdBy, String currency, SalesOrder order) {}

    private static final String SELECT = """
        SELECT o.sales_order_id, o.customer_id, o.sales_territory_id, o.order_number, c.customer_code,
               bs.site_code AS bill_to, ss.site_code AS ship_to, t.territory_code, e.employee_code, pl.price_list_code,
               o.payment_term_code, o.currency_code, o.exchange_rate_to_jpy, o.order_channel, o.customer_po_number,
               o.order_date, o.requested_delivery_date, o.status, o.cancel_reason_code,
               o.subtotal_amount, o.tax_amount, o.total_amount,
               o.created_at, o.created_by, o.updated_at, o.updated_by, o.row_version
        FROM sales.sales_order o
        JOIN mdm.customer c ON c.customer_id = o.customer_id
        JOIN mdm.customer_site bs ON bs.customer_site_id = o.bill_to_site_id
        JOIN mdm.customer_site ss ON ss.customer_site_id = o.ship_to_site_id
        JOIN mdm.sales_territory t ON t.sales_territory_id = o.sales_territory_id
        JOIN mdm.price_list pl ON pl.price_list_id = o.price_list_id
        LEFT JOIN mdm.employee e ON e.employee_id = o.sales_rep_id
        """;

    private final JdbcClient jdbc;
    private final Tx tx;
    private final DataScope scope;
    private final Outbox outbox;

    public SalesOrderService(JdbcClient jdbc, Tx tx, DataScope scope, Outbox outbox) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.scope = scope;
        this.outbox = outbox;
    }

    // ------------------------------------------------------------------ read

    private static Header header(ResultSet rs) throws SQLException {
        SalesOrder o = new SalesOrder(rs.getString("order_number"), rs.getString("customer_code"), rs.getString("bill_to"),
            rs.getString("ship_to"), rs.getString("territory_code"), rs.getString("employee_code"),
            rs.getString("price_list_code"), rs.getString("payment_term_code"), rs.getString("currency_code"),
            Money.str(rs.getBigDecimal("exchange_rate_to_jpy")), rs.getString("order_channel"),
            rs.getString("customer_po_number"), rs.getObject("order_date", LocalDate.class),
            rs.getObject("requested_delivery_date", LocalDate.class), rs.getString("status"),
            rs.getString("cancel_reason_code"), Money.str(rs.getBigDecimal("subtotal_amount")),
            Money.str(rs.getBigDecimal("tax_amount")), Money.str(rs.getBigDecimal("total_amount")), List.of(),
            Audit.from(rs));
        return new Header(rs.getLong("sales_order_id"), rs.getLong("customer_id"), rs.getLong("sales_territory_id"),
            rs.getString("customer_code"), rs.getString("status"), rs.getInt("row_version"), rs.getString("created_by"),
            rs.getString("currency_code"), o);
    }

    private List<SalesOrder> withLines(List<Header> headers) {
        if (headers.isEmpty()) return List.of();
        Map<Long, List<Line>> lines = new HashMap<>();
        jdbc.sql("""
                SELECT l.sales_order_id, l.line_number, p.sku, w.warehouse_code, l.quantity_ordered, l.quantity_shipped,
                       l.quantity_cancelled, l.unit_list_price, l.unit_price, l.discount_rate, l.line_amount,
                       l.tax_category_code, l.tax_rate, l.line_status
                FROM sales.sales_order_line l
                JOIN mdm.product p ON p.product_id = l.product_id
                JOIN mdm.warehouse w ON w.warehouse_id = l.warehouse_id
                WHERE l.sales_order_id = ANY(:ids) ORDER BY l.sales_order_id, l.line_number
                """).param("ids", headers.stream().map(Header::id).toArray(Long[]::new))
            .query(rs -> {
                lines.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Line(rs.getInt(2), rs.getString(3),
                    rs.getString(4), Money.str(rs.getBigDecimal(5)), Money.str(rs.getBigDecimal(6)),
                    Money.str(rs.getBigDecimal(7)), Money.str(rs.getBigDecimal(8)), Money.str(rs.getBigDecimal(9)),
                    Money.str(rs.getBigDecimal(10)), Money.str(rs.getBigDecimal(11)), rs.getString(12),
                    Money.str(rs.getBigDecimal(13)), rs.getString(14)));
            });
        return headers.stream().map(h -> {
            SalesOrder o = h.order();
            return new SalesOrder(o.orderNumber(), o.customerCode(), o.billToSiteCode(), o.shipToSiteCode(),
                o.territoryCode(), o.salesRepCode(), o.priceListCode(), o.paymentTermCode(), o.currencyCode(),
                o.exchangeRateToJpy(), o.orderChannel(), o.customerPoNumber(), o.orderDate(), o.requestedDeliveryDate(),
                o.status(), o.cancelReasonCode(), o.subtotalAmount(), o.taxAmount(), o.totalAmount(),
                lines.getOrDefault(h.id(), List.of()), o.audit());
        }).toList();
    }

    Header lockHeader(String orderNumber) {
        Header h = jdbc.sql(SELECT + " WHERE o.order_number = :n FOR UPDATE OF o").param("n", orderNumber)
            .query((rs, i) -> header(rs)).optional()
            .orElseThrow(() -> ApiException.notFound("Sales order", orderNumber));
        scope.assertVisible(h.territoryId(), "Sales order", orderNumber);
        return h;
    }

    public SalesOrder load(String orderNumber) {
        Header h = jdbc.sql(SELECT + " WHERE o.order_number = :n").param("n", orderNumber)
            .query((rs, i) -> header(rs)).optional()
            .orElseThrow(() -> ApiException.notFound("Sales order", orderNumber));
        scope.assertVisible(h.territoryId(), "Sales order", orderNumber);
        return withLines(List.of(h)).getFirst();
    }

    public SalesOrder get(String orderNumber) {
        return tx.read(() -> load(orderNumber));
    }

    public Page<SalesOrder> list(OffsetDateTime since, String cursor, Integer limitParam, String customerCode, String status,
                                 LocalDate from, LocalDate to) {
        int limit = Cursor.limit(limitParam);
        Cursor c = Cursor.decode(cursor);
        return tx.read(() -> {
            List<Long> visible = scope.territories();
            List<Header> rows = jdbc.sql(SELECT + """
                    WHERE (CAST(:since AS timestamptz) IS NULL OR o.updated_at >= CAST(:since AS timestamptz))
                      AND (CAST(:cAt AS timestamptz) IS NULL OR (o.updated_at, o.order_number) > (CAST(:cAt AS timestamptz), CAST(:cKey AS text)))
                      AND (CAST(:cust AS text) IS NULL OR c.customer_code = CAST(:cust AS text))
                      AND (CAST(:status AS text) IS NULL OR o.status = CAST(:status AS text))
                      AND (CAST(:from AS date) IS NULL OR o.order_date >= CAST(:from AS date))
                      AND (CAST(:to AS date) IS NULL OR o.order_date <= CAST(:to AS date))
                      AND """ + DataScope.predicate("o.sales_territory_id", visible) + """
                    ORDER BY o.updated_at, o.order_number LIMIT :lim
                    """)
                .param("since", since).param("cAt", c == null ? null : c.updatedAt()).param("cKey", c == null ? null : c.key())
                .param("cust", customerCode).param("status", status).param("from", from).param("to", to)
                .param("scopeTerritories", DataScope.array(visible)).param("lim", limit + 1)
                .query((rs, i) -> header(rs)).list();
            return Page.of(withLines(rows), limit, o -> o.audit().updatedAt(), SalesOrder::orderNumber);
        });
    }

    // ---------------------------------------------------------------- create

    private record CustomerCtx(long id, long territoryId, Long managerId, long priceListId, String priceListCurrency,
                               String paymentTerm, String currency, String taxTreatment, String creditStatus,
                               boolean active) {}

    private record ProductCtx(long id, String uom, String taxCategory, LocalDate sellStart, LocalDate sellEnd) {}

    public SalesOrder create(SalesOrderInput in) {
        CurrentPrincipal p = CurrentPrincipal.get();
        CustomerCtx cust = jdbc.sql("""
                SELECT c.customer_id, c.sales_territory_id, c.account_manager_id, c.price_list_id, pl.currency_code,
                       c.payment_term_code, c.currency_code, c.tax_treatment, c.credit_status, c.is_active
                FROM mdm.customer c JOIN mdm.price_list pl ON pl.price_list_id = c.price_list_id
                WHERE c.customer_code = :code
                """).param("code", in.customerCode())
            .query((rs, i) -> new CustomerCtx(rs.getLong(1), rs.getLong(2), (Long) rs.getObject(3), rs.getLong(4),
                rs.getString(5).trim(), rs.getString(6), rs.getString(7).trim(), rs.getString(8), rs.getString(9),
                rs.getBoolean(10)))
            .optional()
            .orElseThrow(() -> ApiException.unprocessable("unknown-reference", "Unknown customerCode '" + in.customerCode() + "'"));
        scope.assertVisible(cust.territoryId(), "Customer", in.customerCode());
        if (!cust.active()) throw ApiException.unprocessable("customer-inactive", "Customer is inactive");
        if (cust.creditStatus().equals("BLOCKED")) {
            throw ApiException.unprocessable("customer-blocked", "Customer is blocked for new orders");
        }
        if (!cust.priceListCurrency().equals(cust.currency())) {
            throw ApiException.unprocessable("configuration", "Customer currency does not match its price list");
        }
        long billTo = site(cust.id(), in.billToSiteCode(), "BILL_TO");
        long shipTo = site(cust.id(), in.shipToSiteCode(), "SHIP_TO");
        BigDecimal rate = cust.currency().equals("JPY") ? BigDecimal.ONE : jdbc.sql("""
                SELECT rate_to_jpy FROM ref.exchange_rate
                WHERE currency_code = :c AND rate_date <= :d ORDER BY rate_date DESC LIMIT 1
                """).param("c", cust.currency()).param("d", in.orderDate()).query(BigDecimal.class).optional()
            .orElseThrow(() -> ApiException.unprocessable("exchange-rate", "No exchange rate for " + cust.currency()));
        long defaultWarehouse = defaultWarehouse(shipTo);

        String orderNumber = "SO-" + in.orderDate().format(DateTimeFormatter.ofPattern("yyyyMM")) + "-"
            + String.format("%06d", jdbc.sql("SELECT nextval('sales.sales_order_number_seq')").query(Long.class).single());
        long orderId = jdbc.sql("""
                INSERT INTO sales.sales_order (order_number, customer_id, bill_to_site_id, ship_to_site_id,
                    sales_territory_id, sales_rep_id, price_list_id, payment_term_code, currency_code, exchange_rate_to_jpy,
                    order_channel, customer_po_number, order_date, requested_delivery_date, note)
                VALUES (:n, :c, :bill, :ship, :terr, :rep, :pl, :term, :cur, :rate, :ch, :po, :od, :rdd, :note)
                RETURNING sales_order_id
                """)
            .param("n", orderNumber).param("c", cust.id()).param("bill", billTo).param("ship", shipTo)
            .param("terr", cust.territoryId()).param("rep", cust.managerId()).param("pl", cust.priceListId())
            .param("term", cust.paymentTerm()).param("cur", cust.currency()).param("rate", rate)
            .param("ch", in.orderChannel()).param("po", in.customerPoNumber()).param("od", in.orderDate())
            .param("rdd", in.requestedDeliveryDate()).param("note", in.note())
            .query(Long.class).single();

        int minor = BusinessCalendar.minorUnit(cust.currency());
        boolean canOverride = p.hasAnyRole(Roles.SALES_MANAGER, Roles.ADMIN)
            && SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("SCOPE_orders.price_override"));
        int lineNo = 0;
        for (LineInput li : in.lines()) {
            lineNo++;
            ProductCtx prod = jdbc.sql("""
                    SELECT product_id, uom_code, tax_category_code, sell_start_date, sell_end_date FROM mdm.product WHERE sku = :sku
                    """).param("sku", li.sku())
                .query((rs, i) -> new ProductCtx(rs.getLong(1), rs.getString(2), rs.getString(3),
                    rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class)))
                .optional()
                .orElseThrow(() -> ApiException.unprocessable("unknown-reference", "Unknown sku '" + li.sku() + "'"));
            if (in.orderDate().isBefore(prod.sellStart())
                || (prod.sellEnd() != null && !in.orderDate().isBefore(prod.sellEnd()))) {
                throw ApiException.unprocessable("not-sellable", li.sku() + " is not sellable on " + in.orderDate());
            }
            BigDecimal qty = Money.required("quantity", li.quantity());
            if (qty.signum() <= 0) throw ApiException.badRequest("quantity must be positive");
            BigDecimal listPrice = jdbc.sql("""
                    SELECT unit_price FROM mdm.price_list_item
                    WHERE price_list_id = :pl AND product_id = :p AND valid_from <= :d AND (valid_to IS NULL OR valid_to > :d)
                    """).param("pl", cust.priceListId()).param("p", prod.id()).param("d", in.orderDate())
                .query(BigDecimal.class).optional()
                .orElseThrow(() -> ApiException.unprocessable("no-price", "No price for " + li.sku() + " on " + in.orderDate()));
            BigDecimal unitPrice = listPrice;
            BigDecimal discount = BigDecimal.ZERO;
            if (li.unitPrice() != null || li.discountRate() != null) {
                if (!canOverride) {
                    throw ApiException.forbidden("Price override requires sales.manager and scope orders.price_override");
                }
                if (li.unitPrice() != null) unitPrice = Money.required("unitPrice", li.unitPrice());
                if (li.discountRate() != null) discount = Money.required("discountRate", li.discountRate());
            }
            String taxCategory = cust.taxTreatment().equals("EXPORT") ? "EXPORT" : prod.taxCategory();
            BigDecimal taxRate = jdbc.sql("""
                    SELECT rate FROM ref.tax_rate
                    WHERE tax_category_code = :t AND valid_from <= :d AND (valid_to IS NULL OR valid_to > :d)
                    """).param("t", taxCategory).param("d", in.orderDate()).query(BigDecimal.class).single();
            BigDecimal amount = Money.round(qty.multiply(unitPrice).multiply(BigDecimal.ONE.subtract(discount)), minor);
            jdbc.sql("""
                    INSERT INTO sales.sales_order_line (sales_order_id, line_number, product_id, warehouse_id, uom_code,
                        quantity_ordered, unit_list_price, unit_price, discount_rate, line_amount, tax_category_code, tax_rate,
                        requested_delivery_date)
                    VALUES (:o, :n, :p, :w, :uom, :q, :lp, :up, :disc, :amt, :tc, :tr, :rdd)
                    """)
                .param("o", orderId).param("n", lineNo).param("p", prod.id())
                .param("w", li.warehouseCode() == null ? defaultWarehouse : warehouse(li.warehouseCode()))
                .param("uom", prod.uom()).param("q", qty).param("lp", listPrice).param("up", unitPrice)
                .param("disc", discount).param("amt", amount).param("tc", taxCategory).param("tr", taxRate)
                .param("rdd", li.requestedDeliveryDate() == null ? in.requestedDeliveryDate() : li.requestedDeliveryDate())
                .update();
        }
        jdbc.sql("""
                WITH per_rate AS (
                    SELECT sum(line_amount) AS taxable, tax_rate FROM sales.sales_order_line
                    WHERE sales_order_id = :o GROUP BY tax_rate
                ), t AS (
                    SELECT sum(taxable) AS sub, sum(trunc(taxable * tax_rate, :minor)) AS tax FROM per_rate
                )
                UPDATE sales.sales_order SET subtotal_amount = t.sub, tax_amount = t.tax, total_amount = t.sub + t.tax
                FROM t WHERE sales_order_id = :o
                """).param("o", orderId).param("minor", minor).update();
        SalesOrder created = load(orderNumber);
        outbox.publish("SalesOrder", orderNumber, "SalesOrderCreated", in.orderDate(), created);
        return created;
    }

    private long site(long customerId, String siteCode, String usage) {
        return jdbc.sql("""
                SELECT customer_site_id FROM mdm.customer_site
                WHERE customer_id = :c AND is_active AND site_usage IN (:usage, 'BOTH')
                  AND (CAST(:code AS text) IS NULL OR site_code = CAST(:code AS text))
                ORDER BY site_code LIMIT 1
                """).param("c", customerId).param("usage", usage).param("code", siteCode)
            .query(Long.class).optional()
            .orElseThrow(() -> ApiException.unprocessable("unknown-reference",
                "No active " + usage + " site" + (siteCode == null ? "" : " '" + siteCode + "'")));
    }

    private long warehouse(String code) {
        return jdbc.sql("SELECT warehouse_id FROM mdm.warehouse WHERE warehouse_code = :c AND is_active").param("c", code)
            .query(Long.class).optional()
            .orElseThrow(() -> ApiException.unprocessable("unknown-reference", "Unknown warehouseCode '" + code + "'"));
    }

    /** West Japan ships from Kansai, everything else (incl. export) from Kanto. */
    private long defaultWarehouse(long shipToSiteId) {
        return jdbc.sql("""
                SELECT w.warehouse_id FROM mdm.customer_site s
                JOIN ref.region r ON r.country_code = s.country_code AND r.region_code = s.region_code
                JOIN mdm.warehouse w ON w.warehouse_code =
                     CASE WHEN r.area_name IN ('近畿', '中国', '四国', '九州・沖縄') THEN 'WH-KANSAI' ELSE 'WH-KANTO' END
                WHERE s.customer_site_id = :s
                UNION ALL
                SELECT warehouse_id FROM (SELECT warehouse_id FROM mdm.warehouse WHERE is_active ORDER BY warehouse_code LIMIT 1) f
                LIMIT 1
                """).param("s", shipToSiteId).query(Long.class).single();
    }

    // --------------------------------------------------------------- actions

    /** Exposure in JPY = open receivables + shipped-not-invoiced + open order backlog (all tax included). */
    BigDecimal exposureJpy(long customerId) {
        return jdbc.sql("""
                SELECT
                  COALESCE((SELECT sum((i.total_amount - COALESCE((SELECT sum(a.applied_amount) FROM ar.receipt_application a
                                                                   WHERE a.invoice_id = i.invoice_id), 0)) * i.exchange_rate_to_jpy)
                            FROM billing.invoice i WHERE i.customer_id = :c AND i.status = 'ISSUED'), 0)
                + COALESCE((SELECT sum(sl.quantity * l.unit_price * (1 - l.discount_rate) * (1 + l.tax_rate) * o.exchange_rate_to_jpy)
                            FROM fulfillment.shipment_line sl
                            JOIN fulfillment.shipment s ON s.shipment_id = sl.shipment_id
                            JOIN sales.sales_order_line l ON l.sales_order_line_id = sl.sales_order_line_id
                            JOIN sales.sales_order o ON o.sales_order_id = l.sales_order_id
                            WHERE o.customer_id = :c AND s.status IN ('SHIPPED', 'DELIVERED')
                              AND NOT EXISTS (SELECT 1 FROM billing.invoice_line il JOIN billing.invoice i ON i.invoice_id = il.invoice_id
                                              WHERE il.shipment_line_id = sl.shipment_line_id AND i.status <> 'VOID')), 0)
                + COALESCE((SELECT sum((l.quantity_ordered - l.quantity_shipped - l.quantity_cancelled)
                                       * l.unit_price * (1 - l.discount_rate) * (1 + l.tax_rate) * o.exchange_rate_to_jpy)
                            FROM sales.sales_order_line l JOIN sales.sales_order o ON o.sales_order_id = l.sales_order_id
                            WHERE o.customer_id = :c AND o.status IN ('CONFIRMED', 'PARTIALLY_SHIPPED')
                              AND l.line_status <> 'CANCELLED'), 0)
                """).param("c", customerId).query(BigDecimal.class).single();
    }

    public SalesOrder confirm(String orderNumber, int expectedVersion) {
        return tx.run(() -> {
            Header h = lockHeader(orderNumber);
            ETags.check(expectedVersion, h.rowVersion(), "Sales order");
            if (!h.status().equals("DRAFT")) throw ApiException.invalidState("Only DRAFT orders can be confirmed");
            record Credit(BigDecimal limit, String status) {}
            Credit credit = jdbc.sql("SELECT credit_limit_jpy, credit_status FROM mdm.customer WHERE customer_id = :c")
                .param("c", h.customerId()).query((rs, i) -> new Credit(rs.getBigDecimal(1), rs.getString(2))).single();
            BigDecimal exposure = exposureJpy(h.customerId());
            BigDecimal thisOrder = new BigDecimal(h.order().totalAmount())
                .multiply(new BigDecimal(h.order().exchangeRateToJpy())).setScale(0, RoundingMode.HALF_UP);
            boolean hold = !credit.status().equals("ACTIVE") || exposure.add(thisOrder).compareTo(credit.limit()) > 0;
            String next = hold ? "CREDIT_HOLD" : "CONFIRMED";
            jdbc.sql("UPDATE sales.sales_order SET status = :s WHERE sales_order_id = :id")
                .param("s", next).param("id", h.id()).update();
            if (hold) {
                outbox.publish("SalesOrder", orderNumber, "SalesOrderCreditHeld", null, Outbox.payload(
                    "orderNumber", orderNumber, "customerCode", h.customerCode(),
                    "creditLimitJpy", Money.str(credit.limit()), "creditStatus", credit.status(),
                    "exposureJpy", Money.str(exposure.setScale(0, RoundingMode.HALF_UP)), "orderAmountJpy", Money.str(thisOrder)));
            } else {
                outbox.publish("SalesOrder", orderNumber, "SalesOrderConfirmed", null, Outbox.payload(
                    "orderNumber", orderNumber, "customerCode", h.customerCode(), "orderAmountJpy", Money.str(thisOrder)));
            }
            return load(orderNumber);
        });
    }

    public SalesOrder releaseCreditHold(String orderNumber, int expectedVersion) {
        CurrentPrincipal p = CurrentPrincipal.get();
        return tx.run(() -> {
            Header h = lockHeader(orderNumber);
            ETags.check(expectedVersion, h.rowVersion(), "Sales order");
            if (!h.status().equals("CREDIT_HOLD")) throw ApiException.invalidState("Order is not on credit hold");
            if (h.createdBy().equals(p.name())) {
                throw ApiException.forbidden("Segregation of duties: the order's creator cannot release its credit hold");
            }
            jdbc.sql("UPDATE sales.sales_order SET status = 'CONFIRMED' WHERE sales_order_id = :id").param("id", h.id()).update();
            outbox.publish("SalesOrder", orderNumber, "SalesOrderCreditReleased", null,
                Outbox.payload("orderNumber", orderNumber, "customerCode", h.customerCode()));
            return load(orderNumber);
        });
    }

    public SalesOrder cancel(String orderNumber, int expectedVersion, String reasonCode) {
        return tx.run(() -> {
            Header h = lockHeader(orderNumber);
            ETags.check(expectedVersion, h.rowVersion(), "Sales order");
            if (!Set.of("DRAFT", "CREDIT_HOLD", "CONFIRMED").contains(h.status())) {
                throw ApiException.invalidState("Only DRAFT, CREDIT_HOLD or CONFIRMED orders can be cancelled");
            }
            jdbc.sql("""
                    UPDATE fulfillment.shipment SET status = 'CANCELLED'
                    WHERE sales_order_id = :id AND status IN ('PLANNED', 'PICKED')
                    """).param("id", h.id()).update();
            jdbc.sql("""
                    UPDATE sales.sales_order_line
                    SET quantity_cancelled = quantity_ordered - quantity_shipped, line_status = 'CANCELLED'
                    WHERE sales_order_id = :id
                    """).param("id", h.id()).update();
            jdbc.sql("UPDATE sales.sales_order SET status = 'CANCELLED', cancel_reason_code = :r WHERE sales_order_id = :id")
                .param("r", reasonCode).param("id", h.id()).update();
            outbox.publish("SalesOrder", orderNumber, "SalesOrderCancelled", null,
                Outbox.payload("orderNumber", orderNumber, "customerCode", h.customerCode(), "reasonCode", reasonCode));
            return load(orderNumber);
        });
    }
}
