package com.awj.o2c.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.stream.Stream;

/** 要求で指定された数値の検査と、列の定義 (numeric) に合わせた桁数への丸め。丸めにより、保存する前のエンティティも、保存した後と同じ値を持つ。 */
public final class Decimals {
  private Decimals() {}

  public static BigDecimal parse(String field, Decimal value) {
    return value == null ? null : value.toDecimal(field);
  }

  public static BigDecimal required(String field, Decimal value) {
    return present(field, parse(field, value));
  }

  public static BigDecimal positive(String field, Decimal value) {
    return positive(field, required(field, value));
  }

  /**
   * 要求で指定された金額。
   *
   * @param currencyCode 指定できる通貨
   */
  public static BigDecimal parse(String field, Money value, String currencyCode) {
    if (value == null) return null;
    if (!currencyCode.equals(value.currencyCode())) {
      throw ApiException.unprocessable("currency", field + " must be in " + currencyCode);
    }
    return value.toDecimal(field);
  }

  public static BigDecimal required(String field, Money value, String currencyCode) {
    return present(field, parse(field, value, currencyCode));
  }

  public static BigDecimal positive(String field, Money value, String currencyCode) {
    return positive(field, required(field, value, currencyCode));
  }

  private static BigDecimal present(String field, BigDecimal value) {
    if (value == null) throw ApiException.badRequest(field + " is required");
    return value;
  }

  private static BigDecimal positive(String field, BigDecimal value) {
    if (value.signum() <= 0) throw ApiException.badRequest(field + " must be positive");
    return value;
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
