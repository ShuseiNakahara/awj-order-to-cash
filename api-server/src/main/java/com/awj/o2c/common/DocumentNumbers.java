package com.awj.o2c.common;

import java.time.LocalDate;

/** 伝票番号の書式 (例: SO-202504-000001)。連番は、伝票ごとのシーケンスで採番する。 */
public final class DocumentNumbers {
  private DocumentNumbers() {}

  public static String format(String prefix, LocalDate date, long sequence) {
    return "%s-%tY%<tm-%06d".formatted(prefix, date, sequence);
  }
}
