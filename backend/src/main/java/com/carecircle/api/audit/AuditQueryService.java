package com.carecircle.api.audit;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class AuditQueryService {
    private final JdbcClient jdbc;

    public AuditQueryService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<AuditLogView> forSenior(UUID seniorId, int limit) {
        return jdbc.sql("""
                select id, occurred_at, actor_user_id, actor_type, action, entity_type, entity_id,
                       elderly_profile_id, purpose, request_id, details::text as details
                from audit_logs where elderly_profile_id = :senior
                order by occurred_at desc, id desc limit :limit
                """)
                .param("senior", seniorId)
                .param("limit", Math.min(Math.max(limit, 1), 500))
                .query(AuditLogView.class)
                .list();
    }

    public List<AuditLogView> recent(int limit) {
        return jdbc.sql("""
                select id, occurred_at, actor_user_id, actor_type, action, entity_type, entity_id,
                       elderly_profile_id, purpose, request_id, details::text as details
                from audit_logs order by occurred_at desc, id desc limit :limit
                """)
                .param("limit", Math.min(Math.max(limit, 1), 500))
                .query(AuditLogView.class)
                .list();
    }
}
