package com.awj.o2c.common;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Normalises bank-statement payer names (振込名義) for matching: NFKC folds full-width/half-width kana
 * and letters, and blanks are removed. Note that NFKC turns half-width kana into full-width kana.
 */
public final class PayerNames {
  private PayerNames() {}

  public static String normalize(String s) {
    if (s == null) return null;
    return Normalizer.normalize(s, Normalizer.Form.NFKC)
        .replaceAll("[\\s\\u3000]", "")
        .toUpperCase(Locale.ROOT);
  }
}
