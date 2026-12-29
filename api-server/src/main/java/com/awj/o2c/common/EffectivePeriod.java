package com.awj.o2c.common;

import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.Supplier;

/** 期間ごとの値の履歴 (原価、定価、仕切価格)。期間は終了日を含み、終了日がない期間が最新である。 */
@MappedSuperclass
public abstract class EffectivePeriod extends AuditedEntity {
  @Id private LocalDate startDate;
  private LocalDate endDate;

  protected EffectivePeriod() {}

  protected EffectivePeriod(LocalDate startDate) {
    this.startDate = startDate;
  }

  protected abstract void setValue(BigDecimal value);

  public LocalDate getStartDate() {
    return startDate;
  }

  public LocalDate getEndDate() {
    return endDate;
  }

  public boolean covers(LocalDate date) {
    return !startDate.isAfter(date) && (endDate == null || !endDate.isBefore(date));
  }

  /**
   * {@code from} に始まる期間を開始し、直前の期間をその前日で終了する。最新の期間と開始日が同じ場合は、その値を置き換える。
   *
   * @param latest 最新の期間。まだない場合は null
   * @param history エラーメッセージに使用する、履歴の説明
   */
  public static <P extends EffectivePeriod> P succeed(
      P latest, LocalDate from, BigDecimal value, String history, Supplier<P> create) {
    if (latest != null) {
      if (latest.getStartDate().isAfter(from)) {
        throw ApiException.unprocessable("price-history", "A later " + history);
      }
      if (latest.getStartDate().equals(from)) {
        latest.setValue(value);
        return latest;
      }
      ((EffectivePeriod) latest).endBefore(from);
    }
    P next = create.get();
    next.setValue(value);
    return next;
  }

  void endBefore(LocalDate next) {
    if (endDate == null || !endDate.isBefore(next)) endDate = next.minusDays(1);
  }
}
