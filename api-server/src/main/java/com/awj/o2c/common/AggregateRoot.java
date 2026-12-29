package com.awj.o2c.common;

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Transient;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.AfterDomainEventPublication;
import org.springframework.data.domain.DomainEvents;

/**
 * 集約ルート。登録したドメインイベントは、リポジトリの save の後に Spring Data が発行し、{@link Outbox} が保存する。 events と clearEvents
 * は、遅延読み込みのプロキシが上書きできるように protected にする。パッケージプライベートにすると、プロキシの save でイベントが失われる。
 */
@MappedSuperclass
public abstract class AggregateRoot extends AuditedEntity {
  @Transient private final List<DomainEvent> events = new ArrayList<>();

  protected void raise(DomainEvent event) {
    events.add(event);
  }

  @DomainEvents
  protected List<DomainEvent> events() {
    return List.copyOf(events);
  }

  @AfterDomainEventPublication
  protected void clearEvents() {
    events.clear();
  }
}
