package com.awj.o2c.common;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.time.OffsetDateTime;

/** 監査列。値はデータベースのトリガーだけが設定する。すべてのリソースの表現に、入れ子にせず展開する。 */
@Embeddable
public record Audit(
    @Column(insertable = false, updatable = false) OffsetDateTime createdAt,
    @Column(insertable = false, updatable = false) String createdBy,
    @Column(insertable = false, updatable = false) OffsetDateTime updatedAt,
    @Column(insertable = false, updatable = false) String updatedBy,
    @Column(insertable = false, updatable = false) int rowVersion) {}
