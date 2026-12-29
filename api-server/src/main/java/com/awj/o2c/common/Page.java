package com.awj.o2c.common;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一覧の 1 ページ。
 *
 * @param nextPageToken 最後のページでは null
 */
public record Page<T>(ResourceType type, List<T> items, String nextPageToken) {
  /** 行の配列は、コレクション名と同じ名前の項目に入れる (例: customers)。 */
  @JsonValue
  Map<String, Object> json() {
    Map<String, Object> json = new LinkedHashMap<>();
    json.put(type.collection(), items);
    if (nextPageToken != null) json.put("nextPageToken", nextPageToken);
    return json;
  }
}
