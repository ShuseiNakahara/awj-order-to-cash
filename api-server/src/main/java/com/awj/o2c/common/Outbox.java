package com.awj.o2c.common;

import java.time.LocalDate;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Writes a domain event into integration.outbox_event in the caller's transaction. */
@Component
public class Outbox {
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public Outbox(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void publish(String aggregateType, String aggregateId, String eventType, LocalDate businessDate, Object payload) {
        jdbc.sql("""
                INSERT INTO integration.outbox_event
                    (aggregate_type, aggregate_id, event_type, event_version, business_date, principal, trace_id, payload)
                VALUES (:type, :id, :event, 1, :bd, :principal, :trace, CAST(:payload AS jsonb))
                """)
            .param("type", aggregateType)
            .param("id", aggregateId)
            .param("event", eventType)
            .param("bd", businessDate)
            .param("principal", CurrentPrincipal.get().name())
            .param("trace", MDC.get("traceId"))
            .param("payload", mapper.writeValueAsString(payload))
            .update();
    }

    public static Map<String, Object> payload(Object... kv) {
        java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
