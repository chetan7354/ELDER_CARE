package com.carecircle.api.care;

public enum SeniorStatus {
    /** Created by family; no calls may be placed until the senior (or legal guardian) consents. */
    PENDING_CONSENT,
    /** Consent for scheduled calls is in force. */
    ACTIVE,
    /** Senior withdrew call consent or service paused. Routine calls stop. */
    PAUSED,
    /** Service ended. */
    INACTIVE
}
