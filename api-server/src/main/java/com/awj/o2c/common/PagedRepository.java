package com.awj.o2c.common;

import java.time.Instant;
import java.util.function.Function;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/** 更新日時と業務キーの順に、キーセット方式で一覧を取得するリポジトリ。 */
@NoRepositoryBean
public interface PagedRepository<T extends AuditedEntity, ID>
    extends JpaRepository<T, ID>, JpaSpecificationExecutor<T> {

  /**
   * 条件に合う行の 1 ページを返す。
   *
   * @param key 業務キーの属性。同じ日時に更新された行の順序を決める
   */
  default <R> Page<R> findPage(
      Specification<T> filter,
      PageRequest page,
      String key,
      Function<T, String> toKey,
      Function<T, R> toItem) {
    int limit = PageRequest.limit(page.limit());
    Cursor cursor = Cursor.decode(page.cursor());
    Instant since = page.updatedSince() == null ? null : page.updatedSince().toInstant();
    Specification<T> updated = Specs.atLeast("updatedAt", since);
    if (cursor != null) updated = updated.and(after(cursor, key));
    Specification<T> condition = filter.and(updated);
    Window<T> window =
        findBy(
            condition,
            q -> q.sortBy(Sort.by("updatedAt", key)).limit(limit).scroll(ScrollPosition.offset()));
    String next = null;
    if (window.hasNext()) {
      T last = window.getContent().getLast();
      next = new Cursor(last.getUpdatedAt(), toKey.apply(last)).encode();
    }
    return new Page<>(window.map(toItem).toList(), next);
  }

  /** カーソルより後の行。1 つ目の条件は 2 つ目に含まれるが、索引で読み飛ばすために加える。 */
  private static <T> Specification<T> after(Cursor cursor, String key) {
    return Specs.<T, Instant>atLeast("updatedAt", cursor.updatedAt())
        .and((root, query, cb) ->
            cb.or(
                cb.greaterThan(root.get("updatedAt"), cursor.updatedAt()),
                cb.greaterThan(root.get(key), cursor.key())));
  }
}
