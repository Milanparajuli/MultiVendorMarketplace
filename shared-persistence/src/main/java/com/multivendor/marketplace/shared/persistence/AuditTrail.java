package com.multivendor.marketplace.shared.persistence;

import com.multivendor.marketplace.shared.kernel.web.TraceContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Append-only record of who did what, when and why. Rows are written in the caller's transaction, so an
 * action and its audit entry are saved or rolled back together. The {@code audit_log} table is created by
 * each service's migrations and a database trigger forbids updating or deleting rows.
 *
 * <p>Never put secrets (passwords, tokens, full account numbers) in {@code details}.
 */
public class AuditTrail {

    private final JdbcClient jdbcClient;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final Supplier<String> actorSupplier;

    public AuditTrail(JdbcClient jdbcClient, JsonMapper jsonMapper, Clock clock, Supplier<String> actorSupplier) {
        this.jdbcClient = jdbcClient;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.actorSupplier = actorSupplier;
    }

    public void record(String action, String entityType, Object entityId, Map<String, ?> details) {
        recordAs(actorSupplier.get(), action, entityType, entityId, details);
    }

    /** For actions whose actor is not the token subject, e.g. a login, where the user is not yet authenticated. */
    public void recordAs(String actor, String action, String entityType, Object entityId, Map<String, ?> details) {
        jdbcClient.sql("""
                        insert into audit_log (id, occurred_at, actor, action, entity_type, entity_id, trace_id, details)
                        values (:id, :occurredAt, :actor, :action, :entityType, :entityId, :traceId, cast(:details as jsonb))
                        """)
                .param("id", UuidV7.generate())
                .param("occurredAt", Timestamp.from(clock.instant()))
                .param("actor", actor)
                .param("action", action)
                .param("entityType", entityType)
                .param("entityId", String.valueOf(entityId))
                .param("traceId", TraceContext.currentTraceId())
                .param("details", jsonMapper.writeValueAsString(details == null ? Map.of() : details))
                .update();
    }
}
