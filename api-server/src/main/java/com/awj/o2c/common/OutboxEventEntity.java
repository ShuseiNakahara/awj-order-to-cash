package com.awj.o2c.common;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** ドメインイベント。event_version と occurred_at には、データベースの既定値を使用する。 */
@Entity
@Immutable
@Table(schema = "integration", name = "outbox_event")
public class OutboxEventEntity {
  @Id @GeneratedValue UUID eventId;
  String aggregateType;
  String aggregateId;
  String eventType;
  LocalDate businessDate;
  String principal;
  String traceId;

  @JdbcTypeCode(SqlTypes.JSON)
  String payload;
}
