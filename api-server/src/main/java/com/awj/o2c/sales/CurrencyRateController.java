package com.awj.o2c.sales;

import com.awj.o2c.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/currency-rates")
public class CurrencyRateController {

  /** averageRate holds the TTM (仲値), which orders and invoices are converted at. */
  public record CurrencyRate(
      @NotNull LocalDate currencyRateDate,
      @NotBlank String fromCurrencyCode,
      @NotNull @Pattern(regexp = "JPY") String toCurrencyCode,
      @NotBlank String averageRate,
      @NotBlank String endOfDayRate) {}

  public record CurrencyRates(@NotEmpty List<@Valid CurrencyRate> items) {}

  private final JdbcClient jdbc;
  private final Tx tx;
  private final Refs refs;

  public CurrencyRateController(JdbcClient jdbc, Tx tx, Refs refs) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.refs = refs;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('SCOPE_currency-rates.read')")
  public Map<String, Object> list(
      @RequestParam(required = false) String fromCurrencyCode,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to) {
    return Map.of(
        "items",
        jdbc.sql(
                """
                SELECT currency_rate_date, from_currency_code, to_currency_code, average_rate, end_of_day_rate
                FROM sales.currency_rate
                WHERE (CAST(:cur AS text) IS NULL OR from_currency_code = CAST(:cur AS text))
                  AND currency_rate_date >= COALESCE(CAST(:from AS date), CURRENT_DATE - 31)
                  AND currency_rate_date <= COALESCE(CAST(:to AS date), CURRENT_DATE + 1)
                ORDER BY currency_rate_date, from_currency_code LIMIT 5000
                """)
            .param("cur", fromCurrencyCode)
            .param("from", from)
            .param("to", to)
            .query((rs, i) ->
                new CurrencyRate(
                    rs.getObject(1, LocalDate.class),
                    rs.getString(2),
                    rs.getString(3),
                    Money.str(rs.getBigDecimal(4)),
                    Money.str(rs.getBigDecimal(5))))
            .list());
  }

  @PutMapping
  @PreAuthorize(
      "hasAuthority('SCOPE_currency-rates.write') and hasAnyRole('finance.controller','o2c.admin')")
  public ResponseEntity<Void> upsert(@Valid @RequestBody CurrencyRates in) {
    tx.run(() -> {
      for (CurrencyRate r : in.items()) {
        refs.currency(r.fromCurrencyCode());
        jdbc.sql(
                """
                INSERT INTO sales.currency_rate AS cr
                    (currency_rate_date, from_currency_code, to_currency_code, average_rate, end_of_day_rate)
                VALUES (:d, :f, :t, :avg, :eod)
                ON CONFLICT (currency_rate_date, from_currency_code, to_currency_code)
                DO UPDATE SET average_rate = EXCLUDED.average_rate, end_of_day_rate = EXCLUDED.end_of_day_rate
                WHERE (cr.average_rate, cr.end_of_day_rate) IS DISTINCT FROM (EXCLUDED.average_rate, EXCLUDED.end_of_day_rate)
                """)
            .param("d", r.currencyRateDate())
            .param("f", r.fromCurrencyCode())
            .param("t", r.toCurrencyCode())
            .param("avg", Money.required("averageRate", r.averageRate()))
            .param("eod", Money.required("endOfDayRate", r.endOfDayRate()))
            .update();
      }
      return null;
    });
    return ResponseEntity.noContent().build();
  }
}
