package com.awj.o2c.common;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** ドメインイベント。クラスの名前をイベントの種類として公開する。 */
public interface DomainEvent {
  String aggregateType();

  /** 集約の業務キー。Kafka のメッセージのキーになる。 */
  String aggregateId();

  LocalDate businessDate();

  /** 発行時に評価する。集約は保存済みであり、版数と監査列は確定している。 */
  Object payload();

  /** 項目の順序を保つ JSON オブジェクト。 */
  static Map<String, Object> fields(Object... keysAndValues) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < keysAndValues.length; i += 2) {
      m.put((String) keysAndValues[i], keysAndValues[i + 1]);
    }
    return m;
  }
}
