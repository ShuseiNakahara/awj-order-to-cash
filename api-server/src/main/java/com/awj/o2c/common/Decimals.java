package com.awj.o2c.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.stream.Stream;

/**
 * 10 進数の値。2 進浮動小数点数の誤差を避けるため、API では文字列で受け渡す。 桁数は列の定義 (numeric)
 * に合わせる。そのため、保存する前のエンティティも、保存した後と同じ値を持つ。
 */
public final class Decimals {
  private Decimals() {}

  public static BigDecimal parse(String field, String value) {
    if (value == null) return null;
    try {
      return new BigDecimal(value.trim());
    } catch (NumberFormatException e) {
      throw ApiException.badRequest(field + " must be a decimal string");
    }
  }

  public static BigDecimal required(String field, String value) {
    BigDecimal v = parse(field, value);
    if (v == null) throw ApiException.badRequest(field + " is required");
    return v;
  }

  public static BigDecimal positive(String field, String value) {
    BigDecimal v = required(field, value);
    if (v.signum() <= 0) throw ApiException.badRequest(field + " must be positive");
    return v;
  }

  public static String str(BigDecimal v) {
    return v == null ? null : v.toPlainString();
  }

  /** 円単位の金額。 */
  public static BigDecimal yen(BigDecimal v) {
    return round(v, 0);
  }

  /** 取引通貨の金額と原価。 */
  public static BigDecimal amount(BigDecimal v) {
    return round(v, 2);
  }

  /** 数量と重量。 */
  public static BigDecimal quantity(BigDecimal v) {
    return round(v, 3);
  }

  /** 単価と率。 */
  public static BigDecimal price(BigDecimal v) {
    return round(v, 4);
  }

  public static BigDecimal exchangeRate(BigDecimal v) {
    return round(v, 6);
  }

  private static BigDecimal round(BigDecimal v, int scale) {
    return v == null ? null : v.setScale(scale, RoundingMode.HALF_UP);
  }

  public static BigDecimal sum(Stream<BigDecimal> values) {
    return values.reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
