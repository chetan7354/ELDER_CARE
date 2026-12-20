package com.carecircle.api.calls;

public enum CheckinState {
    SCHEDULED, CALLING, IN_CONVERSATION, RETRY_WAIT,
    COMPLETED, COMPLETED_WITH_CONCERN, EMERGENCY_FLAGGED, UNREACHABLE,
    SKIPPED_NO_CONSENT, SKIPPED_PAUSED;

    public boolean isTerminal() {
        return switch (this) {
            case COMPLETED, COMPLETED_WITH_CONCERN, EMERGENCY_FLAGGED, UNREACHABLE, SKIPPED_NO_CONSENT, SKIPPED_PAUSED -> true;
            default -> false;
        };
    }
}
