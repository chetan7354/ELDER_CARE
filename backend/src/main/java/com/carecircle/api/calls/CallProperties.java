package com.carecircle.api.calls;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Default retry policy. Per-senior policies (escalation_policies) arrive in Phase 4.
 * attemptOffsetsMinutes are measured from the scheduled time: [0, 10, 25, 45] = 4 attempts in 45 minutes.
 */
@ConfigurationProperties(prefix = "app.calls")
public record CallProperties(List<Integer> attemptOffsetsMinutes, long answerTimeoutSeconds, int transcriptRetentionDays,
                             int materializeHoursAhead) {
    public CallProperties {
        if (attemptOffsetsMinutes == null || attemptOffsetsMinutes.isEmpty()) attemptOffsetsMinutes = List.of(0, 10, 25, 45);
        if (answerTimeoutSeconds <= 0) answerTimeoutSeconds = 180;
        if (transcriptRetentionDays <= 0) transcriptRetentionDays = 90;
        if (materializeHoursAhead <= 0) materializeHoursAhead = 36;
    }

    public int maxAttempts() { return attemptOffsetsMinutes.size(); }
}
