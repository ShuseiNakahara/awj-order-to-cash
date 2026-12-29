package com.awj.o2c.common;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, IdempotencyKey.Key> {
  /** 同じキーの別の要求が処理中の場合は、そのトランザクションの終了を待つ。すでに登録されている場合は 0 を返す。 */
  @Modifying
  @Query(
      """
      insert into IdempotencyKey (principal, idempotencyKey, requestMethod, requestPath, requestHash)
      values (:principal, :key, :method, :path, :hash) on conflict do nothing
      """)
  int insertIfAbsent(String principal, String key, String method, String path, String hash);
}
