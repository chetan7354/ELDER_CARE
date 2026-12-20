package com.carecircle.api.identity;

public enum Role {
    FAMILY, SENIOR, RESPONDER, OPS_AGENT, ADMIN;

    public boolean isStaff() {
        return this == OPS_AGENT || this == ADMIN;
    }
}
