package com.awj.o2c.common;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.data.jpa.domain.Specification;

/**
 * 一覧の filter に使用できる項目の定義。AIP-160 の構文のうち、「項目 演算子 値」の比較と、比較をつなぐ AND だけを受け付ける。それ以外は 400 とする。
 *
 * <p>属性は、"customer.accountNumber" のようにエンティティからの経路で指定する。
 */
public final class Filter<T> {
  /** 比較 1 つと、それに続く AND または式の終わり。 */
  private static final Pattern COMPARISON =
      Pattern.compile(
          "\\G\\s*([A-Za-z]+)\\s*(<=|>=|<|>|=)\\s*(\"[^\"]*\"|-?[0-9]+)(\\s+AND(?=\\s)|\\s*$)");

  private final Map<String, Field<?>> fields = new LinkedHashMap<>();

  /** 更新日時の範囲。増分抽出に使用する。 */
  public Filter<T> updateTime() {
    Function<String, Instant> parse = v -> OffsetDateTime.parse(v).toInstant();
    return add("updateTime", new Field<>("updatedAt", "< <= > >=", quoted(parse)));
  }

  public <V extends Comparable<? super V>> Filter<T> equal(
      String field, String attribute, Function<String, V> parse) {
    return add(field, new Field<>(attribute, "=", quoted(parse)));
  }

  /** 値が、引用符で囲まない整数である項目。 */
  public Filter<T> equalInteger(String field, String attribute) {
    return add(field, new Field<>(attribute, "=", Integer::valueOf));
  }

  public <V extends Comparable<? super V>> Filter<T> compare(
      String field, String attribute, Function<String, V> parse) {
    return add(field, new Field<>(attribute, "= < <= > >=", quoted(parse)));
  }

  private Filter<T> add(String name, Field<?> field) {
    fields.put(name, field);
    return this;
  }

  private static <V> Function<String, V> quoted(Function<String, V> parse) {
    return literal -> {
      if (!literal.startsWith("\"")) throw new IllegalArgumentException("quotes are required");
      return parse.apply(literal.substring(1, literal.length() - 1));
    };
  }

  /** 式を検索条件に変換する。空の式は、すべての行を対象とする。 */
  public Specification<T> parse(String expression) {
    Specification<T> result = Specification.unrestricted();
    if (expression.isBlank()) return result;
    Matcher m = COMPARISON.matcher(expression);
    do {
      if (!m.find()) {
        throw ApiException.badRequest(
            "filter must be comparisons such as 'field = \"value\"', joined by AND");
      }
      Field<?> field = fields.get(m.group(1));
      if (field == null || !field.supports(m.group(2))) {
        throw ApiException.badRequest(
            "filter does not support '" + m.group(1) + " " + m.group(2) + "'");
      }
      try {
        result = result.and(field.condition(m.group(2), m.group(3)));
      } catch (RuntimeException e) {
        throw ApiException.badRequest("filter has an invalid value for " + m.group(1));
      }
    } while (m.group(4).endsWith("AND"));
    return result;
  }

  /**
   * @param operators 使用できる演算子。空白で区切る
   */
  private record Field<V extends Comparable<? super V>>(
      String attribute, String operators, Function<String, V> parse) {

    boolean supports(String operator) {
      return (" " + operators + " ").contains(" " + operator + " ");
    }

    <E> Specification<E> condition(String operator, String literal) {
      V value = parse.apply(literal);
      return (root, query, cb) -> {
        var path = Specs.<V>path(root, attribute);
        return switch (operator) {
          case "<" -> cb.lessThan(path, value);
          case "<=" -> cb.lessThanOrEqualTo(path, value);
          case ">" -> cb.greaterThan(path, value);
          case ">=" -> cb.greaterThanOrEqualTo(path, value);
          default -> cb.equal(path, value);
        };
      };
    }
  }
}
