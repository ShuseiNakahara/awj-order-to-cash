package com.awj.o2c.finance;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface FiscalPeriodRepository
    extends Repository<FiscalPeriodEntity, FiscalPeriodEntity.Key> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<FiscalPeriodEntity> findForUpdateByFiscalYearAndFiscalPeriod(
      int fiscalYear, int fiscalPeriod);

  /** 締めた日時には、監査列と同じくデータベースの時計を使用する。 */
  @Modifying
  @Query(
      """
      update FiscalPeriodEntity p set p.status = 'CLOSED', p.closedAt = function('clock_timestamp')
      where p.fiscalYear = :fiscalYear and p.fiscalPeriod = :fiscalPeriod
      """)
  void close(int fiscalYear, int fiscalPeriod);

  @Query("from FiscalPeriodEntity p where :date between p.startDate and p.endDate")
  Optional<FiscalPeriodEntity> findByDate(LocalDate date);

  @Query(
      "select min(p.startDate) from FiscalPeriodEntity p where p.status = 'OPEN' and p.startDate > :date")
  Optional<LocalDate> findNextOpenDate(LocalDate date);
}
