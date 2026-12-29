package com.awj.o2c.finance;

import com.awj.o2c.common.PagedRepository;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;

public interface FiscalPeriodRepository extends PagedRepository<FiscalPeriod, FiscalPeriod.Key> {
  @Query("from FiscalPeriod p where :date between p.startDate and p.endDate")
  Optional<FiscalPeriod> findByDate(LocalDate date);

  Optional<FiscalPeriod> findFirstByStatusAndStartDateAfterOrderByStartDate(
      FiscalPeriodStatus status, LocalDate date);
}
