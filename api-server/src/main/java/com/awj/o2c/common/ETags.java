package com.awj.o2c.common;

/** ETag は row_version を引用符で囲んだ値である。If-Match では弱い検証子 (W/) も受け付ける。 */
public final class ETags {
  private ETags() {}

  public static String of(int rowVersion) {
    return "\"" + rowVersion + "\"";
  }

  public static int parseIfMatch(String ifMatch) {
    if (ifMatch == null) throw ApiException.preconditionFailed("If-Match is required");
    String v = ifMatch.trim();
    if (v.startsWith("W/")) v = v.substring(2);
    v = v.replace("\"", "");
    try {
      return Integer.parseInt(v);
    } catch (NumberFormatException e) {
      throw ApiException.badRequest("If-Match must be the ETag returned by the API");
    }
  }

  /** 要求の If-Match を照合する。照合の後に起きた競合は、更新時に @Version で検出する。 */
  public static void check(int expected, AuditedEntity entity, String what) {
    int actual = entity.getRowVersion();
    if (expected != actual) {
      throw ApiException.preconditionFailed(
          what + " was modified concurrently (current ETag \"" + actual + "\")");
    }
  }
}
