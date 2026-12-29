package com.awj.o2c.common;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/** (updated_at, 業務キー) によるキーセット方式のカーソル。ページをまたいでも順序が変わらず、増分抽出のウォーターマークとしても使用できる。 */
record Cursor(Instant updatedAt, String key) {
  String encode() {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString((updatedAt + "|" + key).getBytes(StandardCharsets.UTF_8));
  }

  /** カーソルを指定しない場合は null を返す。 */
  static Cursor decode(String s) {
    if (s == null || s.isBlank()) return null;
    try {
      String raw = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8);
      int i = raw.indexOf('|');
      return new Cursor(Instant.parse(raw.substring(0, i)), raw.substring(i + 1));
    } catch (RuntimeException e) {
      throw ApiException.badRequest("invalid cursor");
    }
  }
}
