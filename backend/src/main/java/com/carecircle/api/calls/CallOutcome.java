package com.carecircle.api.calls;

public enum CallOutcome {
    ANSWERED_ENGAGED, NO_RESPONSE, NO_ANSWER, BUSY, REJECTED, SWITCHED_OFF, NETWORK_FAILURE,
    INVALID_NUMBER, VOICEMAIL, PROVIDER_ERROR, UNKNOWN;

    /** Outcomes where trying again later makes sense. INVALID_NUMBER never retries. */
    public boolean retryable() {
        return this != ANSWERED_ENGAGED && this != INVALID_NUMBER;
    }
}
