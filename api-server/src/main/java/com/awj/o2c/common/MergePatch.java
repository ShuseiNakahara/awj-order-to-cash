package com.awj.o2c.common;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** JSON Merge Patch (RFC 7396)。 */
@Component
public class MergePatch {
  /** すべてのリソースに共通の、API が設定する項目。要求で指定しても無視する。 */
  private static final Set<String> READ_ONLY =
      Set.of("name", "createTime", "creator", "updateTime", "updater", "rowVersion");

  private final ObjectMapper mapper;
  private final Validator validator;

  public MergePatch(ObjectMapper mapper, Validator validator) {
    this.mapper = mapper;
    this.validator = validator;
  }

  /**
   * パッチを現在の表現に適用し、更新できる項目の新しい値を返す。パッチにない項目は、現在の値になる。
   *
   * @param updatable 更新できる項目を持つ record。削除できない項目には、NotNull などの制約を付ける
   * @param readOnly このリソースに固有の、API が設定する項目
   */
  public <T extends Record> T apply(
      Object representation, ObjectNode patch, Class<T> updatable, String... readOnly) {
    JsonNode current = mapper.valueToTree(representation);
    JsonNode merged = merge(current, patch);
    Set<String> checked =
        Stream.concat(
                Stream.concat(READ_ONLY.stream(), Arrays.stream(readOnly)),
                Arrays.stream(updatable.getRecordComponents()).map(c -> c.getName()))
            .collect(Collectors.toSet());
    for (String field : patch.propertyNames()) {
      if (!checked.contains(field) && !Objects.equals(merged.get(field), current.get(field))) {
        throw ApiException.badRequest(field + " cannot be updated");
      }
    }
    T result = read(merged, updatable);
    for (ConstraintViolation<T> v : validator.validate(result)) {
      throw ApiException.badRequest(v.getPropertyPath() + " " + v.getMessage());
    }
    return result;
  }

  private <T> T read(JsonNode merged, Class<T> type) {
    try {
      return mapper.treeToValue(merged, type);
    } catch (JacksonException e) {
      throw ApiException.badRequest("Malformed request");
    }
  }

  /** RFC 7396 の MergePatch 関数。 */
  static JsonNode merge(JsonNode target, JsonNode patch) {
    if (!(patch instanceof ObjectNode changes)) return patch;
    ObjectNode result =
        target instanceof ObjectNode object ? object.deepCopy() : changes.objectNode();
    changes
        .properties()
        .forEach(change -> {
          if (change.getValue().isNull()) result.remove(change.getKey());
          else result.set(change.getKey(), merge(result.get(change.getKey()), change.getValue()));
        });
    return result;
  }
}
