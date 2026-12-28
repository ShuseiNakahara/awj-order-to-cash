package com.awj.o2c.common;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;

/** (updated_at, 業務キー) によるキーセット方式のカーソル。 ページをまたいでも順序が変わらず、増分抽出のウォーターマークとしても使用できる。 */
public record Cursor(OffsetDateTime updatedAt, String key) {
  /** どの行よりも前の日時。条件を指定しないことを表す。 */
  private static final OffsetDateTime BEGINNING = OffsetDateTime.parse("0001-01-01T00:00:00Z");

  public String encode() {
    String raw = updatedAt.toString() + "|" + key;
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  /** カーソルを指定しない場合は、先頭の行より前を指すカーソルを返す。 */
  public static Cursor decode(String s) {
    if (s == null || s.isBlank()) return new Cursor(BEGINNING, "");
    try {
      String raw = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8);
      int i = raw.indexOf('|');
      return new Cursor(OffsetDateTime.parse(raw.substring(0, i)), raw.substring(i + 1));
    } catch (RuntimeException e) {
      throw ApiException.badRequest("invalid cursor");
    }
  }

  public static OffsetDateTime since(OffsetDateTime updatedSince) {
    return updatedSince == null ? BEGINNING : updatedSince;
  }

  public static int limit(Integer limit) {
    if (limit == null) return 100;
    if (limit < 1 || limit > 1000)
      throw ApiException.badRequest("limit must be between 1 and 1000");
    return limit;
  }
}
