package com.awj.o2c.common;

import java.math.BigDecimal;

/** 10 進数 (google.type.Decimal)。2 進浮動小数点数の誤差を避けるため、値を文字列で表す。 */
public record Decimal(String value) {
  public static Decimal of(BigDecimal value) {
    return value == null ? null : new Decimal(value.toPlainString());
  }

  BigDecimal toDecimal(String field) {
    if (value == null || !value.matches("-?[0-9]+(\\.[0-9]+)?")) {
      throw ApiException.badRequest(field + ".value must be a decimal string");
    }
    return new BigDecimal(value);
  }
}
