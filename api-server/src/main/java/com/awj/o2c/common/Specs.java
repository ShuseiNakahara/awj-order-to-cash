package com.awj.o2c.common;

import jakarta.persistence.criteria.Path;
import org.springframework.data.jpa.domain.Specification;

/** 一覧の絞り込み条件。値が null の条件は、すべての行を対象とする。属性は "customer.accountNumber" のように指定する。 */
public final class Specs {
  private Specs() {}

  public static <T> Specification<T> equal(String attribute, Object value) {
    return value == null
        ? Specification.unrestricted()
        : (root, query, cb) -> cb.equal(path(root, attribute), value);
  }

  public static <T, V extends Comparable<? super V>> Specification<T> atLeast(
      String attribute, V value) {
    return value == null
        ? Specification.unrestricted()
        : (root, query, cb) -> cb.greaterThanOrEqualTo(path(root, attribute), value);
  }

  public static <T, V extends Comparable<? super V>> Specification<T> atMost(
      String attribute, V value) {
    return value == null
        ? Specification.unrestricted()
        : (root, query, cb) -> cb.lessThanOrEqualTo(path(root, attribute), value);
  }

  public static <T> Specification<T> after(String attribute, String value) {
    return value == null
        ? Specification.unrestricted()
        : (root, query, cb) -> cb.greaterThan(path(root, attribute), value);
  }

  public static <T> Specification<T> isNull(String attribute) {
    return (root, query, cb) -> cb.isNull(path(root, attribute));
  }

  static <V> Path<V> path(Path<?> root, String attribute) {
    int dot = attribute.indexOf('.');
    return dot < 0
        ? root.get(attribute)
        : path(root.get(attribute.substring(0, dot)), attribute.substring(dot + 1));
  }
}
