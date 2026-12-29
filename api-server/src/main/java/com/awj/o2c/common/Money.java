package com.awj.o2c.common;

import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;

/**
 * 金額 (google.type.Money)。
 *
 * @param units 整数部
 * @param nanos 小数部 (10 億分の 1 単位)。符号は整数部とそろえる
 */
public record Money(@NotBlank String currencyCode, String units, Integer nanos) {
  private static final int NANO_DIGITS = 9;

  public static Money of(BigDecimal amount, String currencyCode) {
    if (amount == null) return null;
    return new Money(
        currencyCode,
        amount.toBigInteger().toString(),
        amount.remainder(BigDecimal.ONE).movePointRight(NANO_DIGITS).intValueExact());
  }

  public static Money yen(BigDecimal amount) {
    return of(amount, "JPY");
  }

  /** 10 進数に変換する。小数第 5 位以下は、保存できる桁数を超えるため受け付けない。 */
  BigDecimal toDecimal(String field) {
    if (units != null && !units.matches("-?[0-9]{1,18}")) {
      throw ApiException.badRequest(field + ".units must be an integer string");
    }
    BigDecimal whole = units == null ? BigDecimal.ZERO : new BigDecimal(units);
    BigDecimal fraction =
        BigDecimal.valueOf(nanos == null ? 0 : nanos, NANO_DIGITS).stripTrailingZeros();
    if (fraction.abs().compareTo(BigDecimal.ONE) >= 0 || fraction.scale() > 4) {
      throw ApiException.badRequest(
          field + ".nanos must be less than one unit, with at most 4 decimal places");
    }
    if (whole.signum() * fraction.signum() < 0) {
      throw ApiException.badRequest(field + ": units and nanos must have the same sign");
    }
    return whole.add(fraction);
  }
}
