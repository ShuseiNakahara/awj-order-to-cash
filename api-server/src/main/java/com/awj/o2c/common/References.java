package com.awj.o2c.common;

import jakarta.persistence.EntityManager;
import org.hibernate.KeyType;
import org.springframework.stereotype.Component;

/** 要求に含まれるコードから、参照先のエンティティを取得する。存在しない場合は 422 を返す。 */
@Component
public class References {
  private final EntityManager em;

  public References(EntityManager em) {
    this.em = em;
  }

  /** 業務キー (@NaturalId) で取得する。同じトランザクションでは、キーごとに 1 回だけ問い合わせる。 */
  public <T> T byKey(Class<T> type, String key, String field) {
    return found(em.find(type, key, KeyType.NATURAL), key, field);
  }

  /** コードを主キーとするエンティティを取得する。 */
  public <T> T byCode(Class<T> type, String code, String field) {
    return found(em.find(type, code), code, field);
  }

  /** 問い合わせずに参照だけを作る。存在しないコードは、外部キー制約で失敗する。 */
  public <T> T reference(Class<T> type, String code) {
    return code == null ? null : em.getReference(type, code);
  }

  private static <T> T found(T entity, String key, String field) {
    if (entity == null) throw ApiException.unknownReference(field, key);
    return entity;
  }
}
