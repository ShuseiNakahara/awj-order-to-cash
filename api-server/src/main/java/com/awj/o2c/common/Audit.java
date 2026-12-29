package com.awj.o2c.common;

import java.time.Instant;

/** 監査列の表現。すべてのリソースの表現に、入れ子にせず展開する。 */
public record Audit(
    Instant createdAt, String createdBy, Instant updatedAt, String updatedBy, int rowVersion) {

  public static Audit of(AuditedEntity e) {
    return new Audit(
        e.getCreatedAt(), e.getCreatedBy(), e.getUpdatedAt(), e.getUpdatedBy(), e.getRowVersion());
  }
}
