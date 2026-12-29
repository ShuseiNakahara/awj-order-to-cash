package com.awj.o2c.sales;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 為替レートの ID (例: usd-jpy-2026-04-01)。換算先の通貨は JPY だけである。 */
record CurrencyRateId(String baseCurrencyCode, LocalDate date) {
  private static final Pattern FORMAT =
      Pattern.compile("([a-z]{3})-jpy-([0-9]{4}-[0-9]{2}-[0-9]{2})");

  /** 形式が誤っている場合は空を返す。 */
  static Optional<CurrencyRateId> parse(String id) {
    Matcher m = FORMAT.matcher(id);
    if (!m.matches()) return Optional.empty();
    try {
      return Optional.of(
          new CurrencyRateId(m.group(1).toUpperCase(Locale.ROOT), LocalDate.parse(m.group(2))));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  @Override
  public String toString() {
    return baseCurrencyCode.toLowerCase(Locale.ROOT) + "-jpy-" + date;
  }
}
