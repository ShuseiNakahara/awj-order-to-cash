package com.awj.o2c.common;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Objects;

/**
 * 一覧の要求。クエリ引数から作成する。
 *
 * <p>pageToken は、前のページの最後の行を表すカーソルに、リソースの種類、filter、asOf
 * のハッシュ値を付けたものである。ページの途中で条件が変わったことを、ハッシュ値で検出する。
 *
 * @param asOf 基準日を受け付けない一覧では使用しない
 */
public record PageRequest(Integer pageSize, String pageToken, String filter, LocalDate asOf) {
  private static final int DEFAULT_SIZE = 100;
  private static final int MAX_SIZE = 1000;

  public PageRequest {
    if (filter == null) filter = "";
  }

  int limit() {
    if (pageSize != null && pageSize < 0) {
      throw ApiException.badRequest("pageSize must not be negative");
    }
    return pageSize == null || pageSize == 0 ? DEFAULT_SIZE : Math.min(pageSize, MAX_SIZE);
  }

  /** 前のページの最後の行を表すカーソル。最初のページでは null を返す。 */
  String cursor(ResourceType type) {
    if (pageToken == null || pageToken.isEmpty()) return null;
    try {
      String raw = new String(Base64.getUrlDecoder().decode(pageToken), StandardCharsets.UTF_8);
      if (raw.startsWith(digest(type))) return raw.substring(digest(type).length());
    } catch (IllegalArgumentException e) {
      throw ApiException.badRequest("pageToken is invalid");
    }
    throw ApiException.badRequest("pageToken is invalid, or the other arguments were changed");
  }

  String nextPageToken(ResourceType type, String cursor) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString((digest(type) + cursor).getBytes(StandardCharsets.UTF_8));
  }

  private String digest(ResourceType type) {
    return "%08x|".formatted(Objects.hash(type.collection(), filter, asOf));
  }
}
