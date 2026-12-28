package com.awj.o2c.common;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;

/** 監査列。値はデータベースのトリガーだけが設定する。すべてのリソースの表現に、入れ子にせず展開する。 */
@Embeddable
public record Audit(
    @Column(insertable = false, updatable = false) OffsetDateTime createdAt,
    @Column(insertable = false, updatable = false) String createdBy,
    @Column(insertable = false, updatable = false) OffsetDateTime updatedAt,
    @Column(insertable = false, updatable = false) String updatedBy,
    @Column(insertable = false, updatable = false) int rowVersion) {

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
