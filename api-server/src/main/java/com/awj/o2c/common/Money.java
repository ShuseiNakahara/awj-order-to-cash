package com.awj.o2c.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Decimal values travel as strings on the API to avoid binary floating point. */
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

    /** Rounds a transaction amount to the currency's minor unit (JPY: 0, USD: 2). */
    public static BigDecimal round(BigDecimal v, int minorUnit) {
        return v.setScale(minorUnit, RoundingMode.HALF_UP);
    }

    /**
     * Consumption tax: computed once per tax rate per document and truncated
     * (切り捨て) toward zero, as most Japanese companies configure it.
     */
    public static BigDecimal tax(BigDecimal taxable, BigDecimal rate, int minorUnit) {
        return taxable.multiply(rate).setScale(minorUnit, RoundingMode.DOWN);
    }
}
