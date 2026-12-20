package com.carecircle.api.identity;

/** Fine-grained permissions for staff on top of their role. */
public enum StaffPermission {
    /** May read seniors' health profiles and (later) call summaries. Every read is audited. */
    HEALTH_DATA,
    /** May approve responder documents (Phase 5). */
    RESPONDER_VERIFY
}
