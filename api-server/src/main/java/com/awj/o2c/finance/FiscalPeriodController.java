package com.awj.o2c.finance;

import com.awj.o2c.common.*;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class FiscalPeriodController {

  public record FiscalPeriod(
      int fiscalYear, int fiscalPeriod, LocalDate startDate, LocalDate endDate, String status) {}

  private final EntityManager em;
  private final FiscalPeriodRepository periods;
  private final Tx tx;
  private final Outbox outbox;

  public FiscalPeriodController(
      EntityManager em, FiscalPeriodRepository periods, Tx tx, Outbox outbox) {
    this.em = em;
    this.periods = periods;
    this.tx = tx;
    this.outbox = outbox;
  }

  @GetMapping("/fiscal-periods")
  @PreAuthorize("hasAuthority('SCOPE_finance.read')")
  public Map<String, Object> list(@RequestParam(required = false) Integer fiscalYear) {
    return Map.of(
        "items",
        em.createQuery(
                """
                select fiscalYear, fiscalPeriod, startDate, endDate, status from FiscalPeriodEntity
                where cast(:fiscalYear as Integer) is null or fiscalYear = :fiscalYear order by startDate
                """,
                FiscalPeriod.class)
            .setParameter("fiscalYear", fiscalYear)
            .getResultList());
  }

  /** 月次締め。締めた期間の日付を持つ計上は、次の未締めの期間に移す。 */
  @PostMapping("/fiscal-periods/{fiscalYear}/{fiscalPeriod}:close")
  @PreAuthorize(
      "hasAuthority('SCOPE_finance.close') and hasAnyRole('finance.controller','o2c.admin')")
  public ResponseEntity<Void> close(@PathVariable int fiscalYear, @PathVariable int fiscalPeriod) {
    tx.run(() -> {
      FiscalPeriodEntity period =
          periods
              .findForUpdateByFiscalYearAndFiscalPeriod(fiscalYear, fiscalPeriod)
              .orElseThrow(
                  () -> ApiException.notFound("Fiscal period", fiscalYear + "/" + fiscalPeriod));
      if (!period.isOpen()) throw ApiException.invalidState("Fiscal period is already closed");
      periods.close(fiscalYear, fiscalPeriod);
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
