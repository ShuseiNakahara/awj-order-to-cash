package com.awj.o2c.finance;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Specs;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class FiscalPeriodService {
  private final FiscalPeriodRepository periods;

  public FiscalPeriodService(FiscalPeriodRepository periods) {
    this.periods = periods;
  }

  public List<FiscalPeriodResponse> list(Integer fiscalYear) {
    return periods.findAll(Specs.equal("fiscalYear", fiscalYear), Sort.by("startDate")).stream()
        .map(FiscalPeriodResponse::of)
        .toList();
  }

  @Transactional
  public void close(int fiscalYear, int fiscalPeriod) {
    FiscalPeriod period =
        periods
            .findById(new FiscalPeriod.Key(fiscalYear, fiscalPeriod))
            .orElseThrow(
                () -> ApiException.notFound("Fiscal period", fiscalYear + "/" + fiscalPeriod));
    period.close();
    periods.saveAndFlush(period);
  }

  /** 計上日。業務日付の会計期間が締められている場合は、次に開いている期間の初日とする。 */
  public LocalDate postingDate(LocalDate businessDate) {
    return periods
        .findByDate(businessDate)
        .flatMap(p ->
            p.isOpen()
                ? Optional.of(businessDate)
                : periods
                    .findFirstByStatusAndStartDateAfterOrderByStartDate(
                        FiscalPeriodStatus.OPEN, businessDate)
                    .map(FiscalPeriod::getStartDate))
        .orElseThrow(() ->
            ApiException.unprocessable(
                "no-open-period", "No open fiscal period for " + businessDate));
  }
}
