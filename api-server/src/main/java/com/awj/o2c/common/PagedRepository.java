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

/** キーセット方式で一覧を取得するリポジトリ。 */
@NoRepositoryBean
public interface PagedRepository<T extends AuditedEntity, ID>
    extends JpaRepository<T, ID>, JpaSpecificationExecutor<T> {

  /**
   * 更新日時と業務キーの順に、条件に合う行の 1 ページを返す。updateTime による増分抽出で、更新日時の索引を使用できる。
   *
   * @param key 業務キーの属性。同じ日時に更新された行の順序を決める
   */
  default <R> Page<R> findPage(
      ResourceType type,
      Specification<T> filter,
      PageRequest page,
      String key,
      Function<T, String> toKey,
      Function<T, R> toItem) {
    return scroll(
        type,
        page,
        filter,
        cursor -> after(Cursor.decode(cursor), key),
        Sort.by("updatedAt", key),
        row -> new Cursor(row.getUpdatedAt(), toKey.apply(row)).encode(),
        toItem);
  }

  /** キーの順に、条件に合う行の 1 ページを返す。 */
  default <R> Page<R> findPageByKey(
      ResourceType type,
      Specification<T> filter,
      PageRequest page,
      String key,
      Function<T, String> toKey,
      Function<T, R> toItem) {
    return findPageByKey(type, filter, page, key, toKey, Function.identity(), toItem);
  }

  /**
   * キーの順に、条件に合う行の 1 ページを返す。
   *
   * @param key 値が一意である属性
   * @param parseKey 文字列に変換したキーを元に戻す関数
   */
  default <R, K extends Comparable<? super K>> Page<R> findPageByKey(
      ResourceType type,
      Specification<T> filter,
      PageRequest page,
      String key,
      Function<T, K> toKey,
      Function<String, K> parseKey,
      Function<T, R> toItem) {
    return scroll(
        type,
        page,
        filter,
        cursor -> Specs.after(key, parseKey.apply(cursor)),
        Sort.by(key),
        row -> toKey.apply(row).toString(),
        toItem);
  }

  private <R> Page<R> scroll(
      ResourceType type,
      PageRequest page,
      Specification<T> filter,
      Function<String, Specification<T>> after,
      Sort sort,
      Function<T, String> toCursor,
      Function<T, R> toItem) {
    String cursor = page.cursor(type);
    Specification<T> condition = cursor == null ? filter : filter.and(parse(after, cursor));
    Window<T> window =
        findBy(condition, q -> q.sortBy(sort).limit(page.limit()).scroll(ScrollPosition.offset()));
    return new Page<>(
        type,
        window.map(toItem).toList(),
        window.hasNext()
            ? page.nextPageToken(type, toCursor.apply(window.getContent().getLast()))
            : null);
  }

  private static <T> Specification<T> parse(
      Function<String, Specification<T>> after, String cursor) {
    try {
      return after.apply(cursor);
    } catch (RuntimeException e) {
      throw ApiException.badRequest("pageToken is invalid");
    }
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
