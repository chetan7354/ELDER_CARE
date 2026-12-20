package com.carecircle.api.audit;

import java.time.Instant;
import java.util.UUID;

public record AuditLogView(long id, Instant occurredAt, UUID actorUserId, String actorType, String action,
                           String entityType, String entityId, UUID elderlyProfileId, String purpose,
                           String requestId, String details) {}
