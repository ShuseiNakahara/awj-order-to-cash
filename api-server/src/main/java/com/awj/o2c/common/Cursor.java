package com.awj.o2c.common;

import java.time.Instant;

/** (updated_at, 業務キー) によるキーセット方式のカーソル。 */
record Cursor(Instant updatedAt, String key) {
  String encode() {
    return updatedAt + "|" + key;
  }

  static Cursor decode(String s) {
    int i = s.indexOf('|');
    return new Cursor(Instant.parse(s.substring(0, i)), s.substring(i + 1));
  }
}
