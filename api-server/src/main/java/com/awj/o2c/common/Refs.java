package com.awj.o2c.common;

import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Resolves business keys in requests to surrogate ids (422 when unknown). */
@Component
public class Refs {
    private final JdbcClient jdbc;

    public Refs(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private long id(String sql, String key, String what) {
        return jdbc.sql(sql).param("k", key).query(Long.class).optional()
            .orElseThrow(() -> ApiException.unprocessable("unknown-reference", "Unknown " + what + " '" + key + "'"));
    }

    /** Next document number, e.g. SO-202504-000001. */
    public static String nextNumber(JdbcClient jdbc, String prefix, LocalDate date, String sequence) {
        long n = jdbc.sql("SELECT nextval(CAST(:s AS regclass))").param("s", sequence).query(Long.class).single();
        return "%s-%tY%<tm-%06d".formatted(prefix, date, n);
    }

    public long territory(String code) {
        return id("SELECT sales_territory_id FROM mdm.sales_territory WHERE territory_code = :k", code, "territoryCode");
    }
    public Long employeeOrNull(String code) {
        return code == null ? null : id("SELECT employee_id FROM mdm.employee WHERE employee_code = :k", code, "employeeCode");
    }
    public long priceList(String code) {
        return id("SELECT price_list_id FROM mdm.price_list WHERE price_list_code = :k", code, "priceListCode");
    }
    public long warehouse(String code) {
        return id("SELECT warehouse_id FROM mdm.warehouse WHERE warehouse_code = :k AND is_active", code, "warehouseCode");
    }
    public long subcategory(String code) {
        return id("SELECT product_subcategory_id FROM mdm.product_subcategory WHERE subcategory_code = :k", code, "subcategoryCode");
    }
    public long customer(String code) {
        return id("SELECT customer_id FROM mdm.customer WHERE customer_code = :k", code, "customerCode");
    }
    public void paymentTerm(String code) {
        id("SELECT 1::bigint FROM ref.payment_term WHERE payment_term_code = :k", code, "paymentTermCode");
    }
    public void currency(String code) {
        id("SELECT 1::bigint FROM ref.currency WHERE currency_code = :k", code, "currencyCode");
    }
}
