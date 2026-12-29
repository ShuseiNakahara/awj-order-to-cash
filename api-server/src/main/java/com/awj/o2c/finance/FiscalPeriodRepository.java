package com.awj.o2c.finance;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface FiscalPeriodRepository
    extends JpaRepository<FiscalPeriod, FiscalPeriod.Key>, JpaSpecificationExecutor<FiscalPeriod> {
  @Query("from FiscalPeriod p where :date between p.startDate and p.endDate")
  Optional<FiscalPeriod> findByDate(LocalDate date);

  Optional<FiscalPeriod> findFirstByStatusAndStartDateAfterOrderByStartDate(
      FiscalPeriodStatus status, LocalDate date);
}
