package com.awj.o2c.common;

import java.time.Instant;

/** 監査列の表現。リソースの表現に、入れ子にせず展開する。 */
public record Audit(
    Instant createTime, String creator, Instant updateTime, String updater, int rowVersion) {

  public static Audit of(AuditedEntity e) {
    return new Audit(
        e.getCreatedAt(), e.getCreatedBy(), e.getUpdatedAt(), e.getUpdatedBy(), e.getRowVersion());
  }
}
