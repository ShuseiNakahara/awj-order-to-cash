package com.awj.o2c.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 2 進浮動小数点数の誤差を避けるため、API では 10 進数の値を文字列で受け渡す。 */
public final class Money {
  private Money() {}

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

  public static String str(BigDecimal v) {
    return v == null ? null : v.toPlainString();
  }

  /** 取引金額を、通貨の最小単位に丸める (JPY: 0 桁、USD: 2 桁)。 */
  public static BigDecimal round(BigDecimal v, int minorUnit) {
    return v.setScale(minorUnit, RoundingMode.HALF_UP);
  }

  /** 消費税。1 枚の伝票につき税率ごとに 1 回だけ計算し、0 に向かって切り捨てる。 日本企業で多く採用されている設定である。 */
  public static BigDecimal tax(BigDecimal taxable, BigDecimal rate, int minorUnit) {
    return taxable.multiply(rate).setScale(minorUnit, RoundingMode.DOWN);
  }
}
