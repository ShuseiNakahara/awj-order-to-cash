package com.awj.o2c.finance;

import com.awj.o2c.common.ApiException;
import com.awj.o2c.common.Filter;
import com.awj.o2c.common.Page;
import com.awj.o2c.common.PageRequest;
import com.awj.o2c.common.ResourceType;
import java.time.LocalDate;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class FiscalPeriodService {
  private static final Filter<FiscalPeriod> FILTER =
      new Filter<FiscalPeriod>().equalInteger("fiscalYear", "fiscalYear");
  private static final Pattern CODE = Pattern.compile("fy([0-9]{4})-p([0-9]{2})");

  private final FiscalPeriodRepository periods;

  public FiscalPeriodService(FiscalPeriodRepository periods) {
    this.periods = periods;
  }

  public Page<FiscalPeriodResponse> list(PageRequest page) {
    return periods.findPageByKey(
        ResourceType.FISCAL_PERIOD,
        FILTER.parse(page.filter()),
        page,
        "startDate",
        FiscalPeriod::getStartDate,
        LocalDate::parse,
        FiscalPeriodResponse::of);
  }

  /**
   * @param code 会計年度と期間の番号 (例: fy2026-p01)
   */
  private FiscalPeriod find(String code) {
    Matcher m = CODE.matcher(code);
    return (m.matches()
            ? periods.findById(
                new FiscalPeriod.Key(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))))
            : Optional.<FiscalPeriod>empty())
        .orElseThrow(() -> ApiException.notFound("Fiscal period", code));
  }

  public FiscalPeriodResponse get(String code) {
    return FiscalPeriodResponse.of(find(code));
  }

  @Transactional
  public FiscalPeriodResponse close(String code) {
    FiscalPeriod period = find(code);
    period.close();
    return FiscalPeriodResponse.of(periods.saveAndFlush(period));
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
