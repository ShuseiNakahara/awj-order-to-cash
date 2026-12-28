package com.awj.o2c.common;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;

/** 監査列。すべてのリソースの表現に、入れ子にせず展開する。 */
public record Audit(
    OffsetDateTime createdAt,
    String createdBy,
    OffsetDateTime updatedAt,
    String updatedBy,
    int rowVersion) {

  public static final String COLUMNS =
      "created_at, created_by, updated_at, updated_by, row_version";

  public static String columns(String alias) {
    return COLUMNS.replaceAll("(\\w+)", alias + ".$1");
  }

  public static Audit from(ResultSet rs) throws SQLException {
    return new Audit(
        rs.getObject("created_at", OffsetDateTime.class),
        rs.getString("created_by"),
        rs.getObject("updated_at", OffsetDateTime.class),
        rs.getString("updated_by"),
        rs.getInt("row_version"));
  }
}
