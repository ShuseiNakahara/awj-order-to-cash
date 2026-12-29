package com.awj.o2c.common;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Debezium が Kafka に送るイベント。event_version には、データベースの既定値を使用する。 */
@Entity
@SuppressWarnings("UnusedVariable") // 追加だけを行うため、値を読むのは Hibernate だけである
@Immutable
@Table(schema = "integration")
public class OutboxEvent {
  @Id @GeneratedValue private UUID eventId;
  private String aggregateType;
  private String aggregateId;
  private String eventType;
  private Instant occurredAt;
  private LocalDate businessDate;
  private String principal;
  private String traceId;

  @JdbcTypeCode(SqlTypes.JSON)
  private String payload;

  protected OutboxEvent() {}

  OutboxEvent(DomainEvent event, String payload, String principal, String traceId) {
    this.aggregateType = event.aggregateType();
    this.aggregateId = event.aggregateId();
    this.eventType = event.getClass().getSimpleName();
    this.occurredAt = BusinessCalendar.now();
    this.businessDate = event.businessDate();
    this.principal = principal;
    this.traceId = traceId;
    this.payload = payload;
  }
}
