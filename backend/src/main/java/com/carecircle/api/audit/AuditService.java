package com.carecircle.api.audit;

import com.carecircle.api.common.ClientInfo;
import com.carecircle.api.common.RequestIdFilter;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Append-only audit trail. {@link #record} joins the caller's transaction so the audit entry and the
 * change commit or roll back together. {@link #recordIndependently} commits on its own, for events that
 * must survive a failed request (failed logins, denied access).
 *
 * Never put secrets or free-text health information in details.
 */
@Service
public class AuditService {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public AuditService(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Entry(UUID actorUserId, String action, String entityType, String entityId,
                        UUID elderlyProfileId, String purpose, Map<String, ?> details) {
        public static Entry of(UUID actor, String action, String entityType, Object entityId, UUID senior) {
            return new Entry(actor, action, entityType, entityId == null ? null : entityId.toString(), senior, null, Map.of());
        }
        public Entry withDetails(Map<String, ?> d) {
            return new Entry(actorUserId, action, entityType, entityId, elderlyProfileId, purpose, d);
        }
        public Entry withPurpose(String p) {
            return new Entry(actorUserId, action, entityType, entityId, elderlyProfileId, p, details);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Entry e) {
        insert(e);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependently(Entry e) {
        insert(e);
    }

    /** For actions taken by the platform itself (scheduler, call engine). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordSystem(Entry e) {
        insert(e, "SYSTEM");
    }

    private void insert(Entry e) {
        insert(e, e.actorUserId() == null ? "ANONYMOUS" : "USER");
    }

    private void insert(Entry e, String actorType) {
        jdbc.sql("""
                insert into audit_logs (actor_user_id, actor_type, action, entity_type, entity_id,
                                        elderly_profile_id, purpose, ip, request_id, details)
                values (:actor, :actorType, :action, :entityType, :entityId, :senior, :purpose, :ip, :requestId, cast(:details as jsonb))
                """)
                .param("actor", e.actorUserId())
                .param("actorType", actorType)
                .param("action", e.action())
                .param("entityType", e.entityType())
                .param("entityId", e.entityId())
                .param("senior", e.elderlyProfileId())
                .param("purpose", e.purpose())
                .param("ip", ClientInfo.ip())
                .param("requestId", MDC.get(RequestIdFilter.REQUEST_ID))
                .param("details", json.writeValueAsString(e.details() == null ? Map.of() : e.details()))
                .update();
    }
}
