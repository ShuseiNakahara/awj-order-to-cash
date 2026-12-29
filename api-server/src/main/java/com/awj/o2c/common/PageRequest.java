package com.awj.o2c.common;

import java.time.OffsetDateTime;

/** 一覧の要求。updatedSince 以後に更新された行を、更新日時と業務キーの順に返す。 */
public record PageRequest(OffsetDateTime updatedSince, String cursor, Integer limit) {
  public static int limit(Integer limit) {
    if (limit == null) return 100;
    if (limit < 1 || limit > 1000)
      throw ApiException.badRequest("limit must be between 1 and 1000");
    return limit;
  }
}
