package com.awj.o2c.common;

import jakarta.persistence.EntityManager;
import org.slf4j.MDC;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** ドメインイベントを、業務データの変更と同じトランザクションで integration.outbox_event に保存する。 */
@Component
public class Outbox {
  private final EntityManager em;
  private final ObjectMapper mapper;

  public Outbox(EntityManager em, ObjectMapper mapper) {
    this.em = em;
    this.mapper = mapper;
  }

  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void store(DomainEvent event) {
    em.persist(
        new OutboxEvent(
            event,
            mapper.writeValueAsString(event.payload()),
            CurrentPrincipal.get().name(),
            MDC.get("traceId")));
  }
}
