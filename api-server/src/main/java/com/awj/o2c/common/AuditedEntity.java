package com.awj.o2c.common;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.time.Instant;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * 監査列と楽観ロックの版数を持つエンティティ。値は、エンティティを INSERT または UPDATE するときに Hibernate と Spring Data が設定する。 版数は HTTP
 * の ETag として公開する。
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class AuditedEntity {
  @CreatedDate
  @Column(updatable = false)
  private Instant createdAt;

  @CreatedBy
  @Column(updatable = false)
  private String createdBy;

  @LastModifiedDate private Instant updatedAt;
  @LastModifiedBy private String updatedBy;
  @Version private int rowVersion = 1;

  public Instant getCreatedAt() {
    return createdAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public int getRowVersion() {
    return rowVersion;
  }

  /** 自身の列が変わらなくても、次の flush で版数を進める。集約の別のテーブルだけを変更した場合と、変更のない PATCH に使用する。 */
  protected void touch() {
    updatedAt = BusinessCalendar.now();
  }
}
