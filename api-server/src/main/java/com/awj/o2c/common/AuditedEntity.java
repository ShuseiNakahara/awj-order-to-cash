package com.awj.o2c.common;

import jakarta.persistence.Embedded;
import jakarta.persistence.MappedSuperclass;

/**
 * 監査列を持つテーブルのエンティティ。監査列はトリガー (tg_touch_row) だけが更新する。
 *
 * <p>row_version に @Version は付けない。付けると Hibernate も版数を管理し、JdbcClient や JPQL の更新で進んだ版数との不一致が起きる。
 * 競合は、行ロックの取得後の ETag の照合か、UPDATE の条件の row_version で検出する。書き込み後の監査列は {@link Tx#sync} の後に読み直す。
 */
@MappedSuperclass
public abstract class AuditedEntity {
  @Embedded private Audit audit;

  public Audit audit() {
    return audit;
  }
}
