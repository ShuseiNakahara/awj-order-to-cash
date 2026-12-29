package com.awj.o2c.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** 業務日付と時刻。時刻は、PostgreSQL の timestamptz と同じマイクロ秒の精度にそろえる。 */
public final class BusinessCalendar {
  public static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");

  private BusinessCalendar() {}

  public static LocalDate today() {
    return LocalDate.now(ZONE);
  }

  public static Instant now() {
    return Instant.now().truncatedTo(ChronoUnit.MICROS);
  }

  /** 要求で指定された日時。指定がない場合は代わりの値を返す。 */
  public static Instant instant(OffsetDateTime value, Instant otherwise) {
    return value == null ? otherwise : value.toInstant().truncatedTo(ChronoUnit.MICROS);
  }
}
