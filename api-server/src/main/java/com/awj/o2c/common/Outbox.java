package com.awj.o2c.common;

import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** 呼び出し元のトランザクションで、ドメインイベントを integration.outbox_event に書き込む。 */
@Component
public class Outbox {
  private final EntityManager em;
  private final ObjectMapper mapper;

  public Outbox(EntityManager em, ObjectMapper mapper) {
    this.em = em;
    this.mapper = mapper;
  }

  public void publish(
      String aggregateType,
      String aggregateId,
      String eventType,
      LocalDate businessDate,
      Object payload) {
    OutboxEventEntity e = new OutboxEventEntity();
    e.aggregateType = aggregateType;
    e.aggregateId = aggregateId;
    e.eventType = eventType;
    e.businessDate = businessDate;
    e.principal = CurrentPrincipal.get().name();
    e.traceId = MDC.get("traceId");
    e.payload = mapper.writeValueAsString(payload);
    em.persist(e);
  }

  public static Map<String, Object> payload(Object... kv) {
    java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }
}
