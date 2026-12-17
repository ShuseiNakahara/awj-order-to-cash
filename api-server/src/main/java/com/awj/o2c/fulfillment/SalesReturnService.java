package com.awj.o2c.fulfillment;

import com.awj.o2c.billing.InvoiceBuilder;
import com.awj.o2c.common.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class SalesReturnService {

    public record ReturnLineInput(@NotNull Integer shipmentLineNumber, @NotBlank String quantity) {}

    public record SalesReturnInput(@NotBlank String shipmentNumber,
                                   @NotBlank @Pattern(regexp = "DEFECTIVE|DAMAGED_IN_TRANSIT|WRONG_ITEM|EXCESS_STOCK|OTHER") String reasonCode,
                                   @NotNull LocalDate requestedDate, @NotEmpty List<@Valid ReturnLineInput> lines) {}

    public record ReceiveInput(@NotNull LocalDate receivedDate,
                               @Pattern(regexp = "RESTOCK|SCRAP|RETURN_TO_VENDOR") String disposition) {}

    public record ReturnLine(int lineNumber, int shipmentLineNumber, String sku, String quantity, String disposition) {}

    public record SalesReturn(String returnNumber, String customerCode, String shipmentNumber, String orderNumber,
                              String reasonCode, String status, LocalDate requestedDate, LocalDate receivedDate,
                              String creditMemoNumber, List<ReturnLine> lines, @JsonUnwrapped Audit audit) {}

    private record Head(long id, long customerId, long territoryId, String status, int rowVersion, SalesReturn ret) {}

    private static final String SELECT = """
        SELECT r.sales_return_id, r.customer_id, c.sales_territory_id, r.return_number, c.customer_code, s.shipment_number,
               o.order_number, r.reason_code, r.status, r.requested_date, r.received_date,
               (SELECT min(invoice_number) FROM billing.invoice i WHERE i.status <> 'VOID'
                  AND i.invoice_id IN (SELECT il.invoice_id FROM billing.invoice_line il
                                       JOIN fulfillment.sales_return_line rl ON rl.sales_return_line_id = il.sales_return_line_id
                                       WHERE rl.sales_return_id = r.sales_return_id)) AS credit_memo,
               r.created_at, r.created_by, r.updated_at, r.updated_by, r.row_version
        FROM fulfillment.sales_return r
        JOIN mdm.customer c ON c.customer_id = r.customer_id
        JOIN fulfillment.shipment s ON s.shipment_id = r.shipment_id
        JOIN sales.sales_order o ON o.sales_order_id = s.sales_order_id
        """;

    private final JdbcClient jdbc;
    private final Tx tx;
    private final DataScope scope;
    private final Outbox outbox;
    private final InvoiceBuilder invoices;

    public SalesReturnService(JdbcClient jdbc, Tx tx, DataScope scope, Outbox outbox, InvoiceBuilder invoices) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.scope = scope;
        this.outbox = outbox;
        this.invoices = invoices;
    }

    private static Head head(ResultSet rs) throws SQLException {
        return new Head(rs.getLong("sales_return_id"), rs.getLong("customer_id"), rs.getLong("sales_territory_id"),
            rs.getString("status"), rs.getInt("row_version"),
            new SalesReturn(rs.getString("return_number"), rs.getString("customer_code"), rs.getString("shipment_number"),
                rs.getString("order_number"), rs.getString("reason_code"), rs.getString("status"),
                rs.getObject("requested_date", LocalDate.class), rs.getObject("received_date", LocalDate.class),
                rs.getString("credit_memo"), List.of(), Audit.from(rs)));
    }

    private List<SalesReturn> withLines(List<Head> heads) {
        if (heads.isEmpty()) return List.of();
        Map<Long, List<ReturnLine>> lines = new HashMap<>();
        jdbc.sql("""
                SELECT rl.sales_return_id, rl.line_number, sl.line_number, p.sku, rl.quantity, rl.disposition
                FROM fulfillment.sales_return_line rl
                JOIN fulfillment.shipment_line sl ON sl.shipment_line_id = rl.shipment_line_id
                JOIN mdm.product p ON p.product_id = sl.product_id
                WHERE rl.sales_return_id = ANY(:ids) ORDER BY 1, 2
                """).param("ids", heads.stream().map(Head::id).toArray(Long[]::new))
            .query(rs -> { lines.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new ReturnLine(rs.getInt(2),
                rs.getInt(3), rs.getString(4), Money.str(rs.getBigDecimal(5)), rs.getString(6))); });
        return heads.stream().map(h -> {
            SalesReturn r = h.ret();
            return new SalesReturn(r.returnNumber(), r.customerCode(), r.shipmentNumber(), r.orderNumber(), r.reasonCode(),
                r.status(), r.requestedDate(), r.receivedDate(), r.creditMemoNumber(),
                lines.getOrDefault(h.id(), List.of()), r.audit());
        }).toList();
    }

    private Head head(String number, boolean lock) {
        Head h = jdbc.sql(SELECT + " WHERE r.return_number = :n" + (lock ? " FOR UPDATE OF r" : ""))
            .param("n", number).query((rs, i) -> head(rs)).optional()
            .orElseThrow(() -> ApiException.notFound("Sales return", number));
        scope.assertVisible(h.territoryId(), "Sales return", number);
        return h;
    }

    public SalesReturn load(String number) {
        return withLines(List.of(head(number, false))).getFirst();
    }

    public SalesReturn get(String number) {
        return tx.read(() -> load(number));
    }

    public Page<SalesReturn> list(OffsetDateTime since, String cursor, Integer limitParam) {
        int limit = Cursor.limit(limitParam);
        Cursor c = Cursor.decode(cursor);
        return tx.read(() -> {
            List<Long> visible = scope.territories();
            List<Head> rows = jdbc.sql(SELECT + """
                    WHERE (CAST(:since AS timestamptz) IS NULL OR r.updated_at >= CAST(:since AS timestamptz))
                      AND (CAST(:cAt AS timestamptz) IS NULL OR (r.updated_at, r.return_number) > (CAST(:cAt AS timestamptz), CAST(:cKey AS text)))
                      AND """ + DataScope.predicate("c.sales_territory_id", visible) + """
                    ORDER BY r.updated_at, r.return_number LIMIT :lim
                    """)
                .param("since", since).param("cAt", c == null ? null : c.updatedAt()).param("cKey", c == null ? null : c.key())
                .param("scopeTerritories", DataScope.array(visible)).param("lim", limit + 1)
                .query((rs, i) -> head(rs)).list();
            return Page.of(withLines(rows), limit, r -> r.audit().updatedAt(), SalesReturn::returnNumber);
        });
    }

    public SalesReturn create(SalesReturnInput in) {
        record Ship(long id, long customerId, long territoryId, String status, LocalDate shipDate) {}
        Ship ship = jdbc.sql("""
                SELECT s.shipment_id, o.customer_id, o.sales_territory_id, s.status, s.ship_date
                FROM fulfillment.shipment s JOIN sales.sales_order o ON o.sales_order_id = s.sales_order_id
                WHERE s.shipment_number = :n FOR UPDATE OF s
                """).param("n", in.shipmentNumber())
            .query((rs, i) -> new Ship(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getObject(5, LocalDate.class)))
            .optional()
            .orElseThrow(() -> ApiException.unprocessable("unknown-reference", "Unknown shipmentNumber '" + in.shipmentNumber() + "'"));
        scope.assertVisible(ship.territoryId(), "Shipment", in.shipmentNumber());
        if (!Set.of("SHIPPED", "DELIVERED").contains(ship.status())) {
            throw ApiException.invalidState("Only shipped goods can be returned");
        }
        if (in.requestedDate().isBefore(ship.shipDate())) {
            throw ApiException.unprocessable("dates", "requestedDate is before the ship date");
        }
        String number = "RT-" + in.requestedDate().format(DateTimeFormatter.ofPattern("yyyyMM")) + "-"
            + String.format("%06d", jdbc.sql("SELECT nextval('fulfillment.sales_return_number_seq')").query(Long.class).single());
        long id = jdbc.sql("""
                INSERT INTO fulfillment.sales_return (return_number, customer_id, shipment_id, reason_code, requested_date)
                VALUES (:n, :c, :s, :r, :d) RETURNING sales_return_id
                """).param("n", number).param("c", ship.customerId()).param("s", ship.id()).param("r", in.reasonCode())
            .param("d", in.requestedDate()).query(Long.class).single();
        int lineNo = 0;
        for (ReturnLineInput li : in.lines()) {
            BigDecimal qty = Money.required("quantity", li.quantity());
            if (qty.signum() <= 0) throw ApiException.badRequest("quantity must be positive");
            record SL(long id, BigDecimal returnable) {}
            SL sl = jdbc.sql("""
                    SELECT sl.shipment_line_id,
                           sl.quantity - COALESCE((SELECT sum(rl.quantity) FROM fulfillment.sales_return_line rl
                                                   JOIN fulfillment.sales_return r ON r.sales_return_id = rl.sales_return_id
                                                   WHERE rl.shipment_line_id = sl.shipment_line_id AND r.status <> 'REJECTED'), 0)
                    FROM fulfillment.shipment_line sl WHERE sl.shipment_id = :s AND sl.line_number = :n
                    """).param("s", ship.id()).param("n", li.shipmentLineNumber())
                .query((rs, i) -> new SL(rs.getLong(1), rs.getBigDecimal(2))).optional()
                .orElseThrow(() -> ApiException.unprocessable("unknown-reference", "Unknown shipmentLineNumber " + li.shipmentLineNumber()));
            if (qty.compareTo(sl.returnable()) > 0) {
                throw ApiException.unprocessable("over-return", "Line " + li.shipmentLineNumber() + ": only "
                    + sl.returnable().stripTrailingZeros().toPlainString() + " can be returned");
            }
            jdbc.sql("""
                    INSERT INTO fulfillment.sales_return_line (sales_return_id, line_number, shipment_line_id, quantity)
                    VALUES (:r, :n, :sl, :q)
                    """).param("r", id).param("n", ++lineNo).param("sl", sl.id()).param("q", qty).update();
        }
        SalesReturn r = load(number);
        outbox.publish("SalesReturn", number, "SalesReturnRequested", in.requestedDate(), r);
        return r;
    }

    public SalesReturn receive(String number, int expectedVersion, ReceiveInput in) {
        return tx.run(() -> {
            Head h = head(number, true);
            ETags.check(expectedVersion, h.rowVersion(), "Sales return");
            if (!h.status().equals("REQUESTED")) throw ApiException.invalidState("Return is " + h.status());
            if (in.receivedDate().isBefore(h.ret().requestedDate())) {
                throw ApiException.unprocessable("dates", "receivedDate is before requestedDate");
            }
            jdbc.sql("UPDATE fulfillment.sales_return SET status = 'RECEIVED', received_date = :d WHERE sales_return_id = :r")
                .param("d", in.receivedDate()).param("r", h.id()).update();
            jdbc.sql("UPDATE fulfillment.sales_return_line SET disposition = :disp WHERE sales_return_id = :r")
                .param("disp", in.disposition() == null ? "RESTOCK" : in.disposition()).param("r", h.id()).update();
            String method = jdbc.sql("""
                    SELECT t.billing_method FROM mdm.customer c JOIN ref.payment_term t USING (payment_term_code)
                    WHERE c.customer_id = :c
                    """).param("c", h.customerId()).query(String.class).single();
            if (method.equals("PER_SHIPMENT")) {
                List<Long> lines = jdbc.sql("SELECT sales_return_line_id FROM fulfillment.sales_return_line WHERE sales_return_id = :r")
                    .param("r", h.id()).query(Long.class).list();
                invoices.issue("CREDIT_MEMO", h.customerId(), null, null, null, in.receivedDate(), List.of(), lines, h.id());
                jdbc.sql("UPDATE fulfillment.sales_return SET status = 'CLOSED' WHERE sales_return_id = :r")
                    .param("r", h.id()).update();
            }
            SalesReturn r = load(number);
            outbox.publish("SalesReturn", number, "SalesReturnReceived", in.receivedDate(), r);
            return r;
        });
    }

    public SalesReturn reject(String number, int expectedVersion) {
        return tx.run(() -> {
            Head h = head(number, true);
            ETags.check(expectedVersion, h.rowVersion(), "Sales return");
            if (!h.status().equals("REQUESTED")) throw ApiException.invalidState("Return is " + h.status());
            jdbc.sql("UPDATE fulfillment.sales_return SET status = 'REJECTED' WHERE sales_return_id = :r")
                .param("r", h.id()).update();
            SalesReturn r = load(number);
            outbox.publish("SalesReturn", number, "SalesReturnRejected", null, r);
            return r;
        });
    }
}
