package com.awj.o2c.common;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Resolves business keys in requests to surrogate ids (422 when unknown). */
@Component
public class Refs {
  public record CurrencyRate(Long id, BigDecimal toJpy) {}

  private final JdbcClient jdbc;

  public Refs(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  private long id(String sql, String key, String what) {
    return jdbc.sql(sql)
        .param("k", key)
        .query(Long.class)
        .optional()
        .orElseThrow(() ->
            ApiException.unprocessable("unknown-reference", "Unknown " + what + " '" + key + "'"));
  }

  /** Next document number, e.g. SO-202504-000001. */
  public static String nextNumber(JdbcClient jdbc, String prefix, LocalDate date, String sequence) {
    long n =
        jdbc.sql("SELECT nextval(CAST(:s AS regclass))")
            .param("s", sequence)
            .query(Long.class)
            .single();
    return "%s-%tY%<tm-%06d".formatted(prefix, date, n);
  }

  public long territory(String code) {
    return id(
        "SELECT territory_id FROM sales.sales_territory WHERE territory_code = :k",
        code,
        "territoryCode");
  }

  public Long salesPersonOrNull(String code) {
    return code == null
        ? null
        : id(
            """
            SELECT s.business_entity_id FROM sales.sales_person s
            JOIN human_resources.employee e ON e.business_entity_id = s.business_entity_id WHERE e.employee_number = :k
            """,
            code,
            "salesPersonNumber");
  }

  public long priceList(String code) {
    return id(
        "SELECT price_list_id FROM sales.price_list WHERE price_list_code = :k",
        code,
        "priceListCode");
  }

  public long location(String code) {
    return id(
        "SELECT location_id FROM production.location WHERE location_code = :k",
        code,
        "locationCode");
  }

  public long shipMethod(String code) {
    return id(
        "SELECT ship_method_id FROM purchasing.ship_method WHERE ship_method_code = :k",
        code,
        "shipMethodCode");
  }

  public long contactType(String name) {
    return id(
        "SELECT contact_type_id FROM person.contact_type WHERE name = :k", name, "contactType");
  }

  public long subcategory(String code) {
    return id(
        "SELECT product_subcategory_id FROM production.product_subcategory WHERE subcategory_code = :k",
        code,
        "subcategoryCode");
  }

  public long customer(String code) {
    return id(
        "SELECT customer_id FROM sales.customer WHERE account_number = :k", code, "accountNumber");
  }

  public long stateProvince(String countryRegionCode, String stateProvinceCode) {
    return id(
        "SELECT state_province_id FROM person.state_province WHERE country_region_code || '-' || state_province_code = :k",
        countryRegionCode + "-" + stateProvinceCode,
        "state or province");
  }

  /** Latest rate to JPY on or before the date. The id is null for JPY itself. */
  public CurrencyRate currencyRate(String currency, LocalDate date) {
    if (currency.equals("JPY")) return new CurrencyRate(null, BigDecimal.ONE);
    return jdbc.sql(
            """
            SELECT currency_rate_id, average_rate FROM sales.currency_rate
            WHERE from_currency_code = :c AND to_currency_code = 'JPY' AND currency_rate_date <= :d
            ORDER BY currency_rate_date DESC LIMIT 1
            """)
        .param("c", currency)
        .param("d", date)
        .query((rs, i) -> new CurrencyRate(rs.getLong(1), rs.getBigDecimal(2)))
        .optional()
        .orElseThrow(
            () -> ApiException.unprocessable("currency-rate", "No currency rate for " + currency));
  }

  public void paymentTerm(String code) {
    id(
        "SELECT 1::bigint FROM finance.payment_term WHERE payment_term_code = :k",
        code,
        "paymentTermCode");
  }

  public void currency(String code) {
    id("SELECT 1::bigint FROM sales.currency WHERE currency_code = :k", code, "currencyCode");
  }
}
