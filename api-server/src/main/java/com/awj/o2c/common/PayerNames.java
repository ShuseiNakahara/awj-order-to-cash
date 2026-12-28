package com.awj.o2c.common;

import java.text.Normalizer;
import java.util.Locale;

/** 銀行の入出金明細の振込名義を、照合のために正規化する。 NFKC で仮名と英字の全角と半角を統一し、空白を取り除く。NFKC は半角カナを全角カナに変換する。 */
public final class PayerNames {
  private PayerNames() {}

  public static String normalize(String s) {
    if (s == null) return null;
    return Normalizer.normalize(s, Normalizer.Form.NFKC)
        .replaceAll("[\\s\\u3000]", "")
        .toUpperCase(Locale.ROOT);
  }
}
