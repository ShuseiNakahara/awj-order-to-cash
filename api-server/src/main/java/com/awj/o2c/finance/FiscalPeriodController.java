package com.awj.o2c.finance;

import com.awj.o2c.common.*;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class FiscalPeriodController {

  public record FiscalPeriod(
      int fiscalYear, int fiscalPeriod, LocalDate startDate, LocalDate endDate, String status) {}

  private final JdbcClient jdbc;
  private final Tx tx;
  private final Outbox outbox;

  public FiscalPeriodController(JdbcClient jdbc, Tx tx, Outbox outbox) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.outbox = outbox;
  }

  @GetMapping("/fiscal-periods")
  @PreAuthorize("hasAuthority('SCOPE_finance.read')")
  public Map<String, Object> list(@RequestParam(required = false) Integer fiscalYear) {
    return Map.of(
        "items",
        jdbc.sql(
                """
                SELECT fiscal_year, fiscal_period, start_date, end_date, status FROM finance.fiscal_period
                WHERE CAST(:fy AS smallint) IS NULL OR fiscal_year = CAST(:fy AS smallint)
                ORDER BY start_date
                """)
            .param("fy", fiscalYear)
            .query((rs, i) ->
                new FiscalPeriod(
                    rs.getInt(1),
                    rs.getInt(2),
                    rs.getObject(3, LocalDate.class),
                    rs.getObject(4, LocalDate.class),
                    rs.getString(5)))
            .list());
  }

  /** 月次締め. Postings dated in a closed period are moved to the next open one. */
  @PostMapping("/fiscal-periods/{fiscalYear}/{fiscalPeriod}:close")
  @PreAuthorize(
      "hasAuthority('SCOPE_finance.close') and hasAnyRole('finance.controller','o2c.admin')")
  public ResponseEntity<Void> close(@PathVariable int fiscalYear, @PathVariable int fiscalPeriod) {
    tx.run(() -> {
      String status =
          jdbc.sql(
                  """
                  SELECT status FROM finance.fiscal_period WHERE fiscal_year = :fy AND fiscal_period = :fp FOR UPDATE
                  """)
              .param("fy", fiscalYear)
              .param("fp", fiscalPeriod)
              .query(String.class)
              .optional()
              .orElseThrow(
                  () -> ApiException.notFound("Fiscal period", fiscalYear + "/" + fiscalPeriod));
      if (status.equals("CLOSED"))
        throw ApiException.invalidState("Fiscal period is already closed");
      jdbc.sql(
              """
              UPDATE finance.fiscal_period SET status = 'CLOSED', closed_at = clock_timestamp()
              WHERE fiscal_year = :fy AND fiscal_period = :fp
              """)
          .param("fy", fiscalYear)
          .param("fp", fiscalPeriod)
          .update();
      outbox.publish(
          "FiscalPeriod",
          fiscalYear + "-" + fiscalPeriod,
          "FiscalPeriodClosed",
          BusinessCalendar.today(),
          Outbox.payload("fiscalYear", fiscalYear, "fiscalPeriod", fiscalPeriod));
      return null;
    });
    return ResponseEntity.noContent().build();
  }
}
