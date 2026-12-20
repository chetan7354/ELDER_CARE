package com.carecircle.api.jobs;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.jobs")
public record JobProperties(boolean enabled, long pollMillis, int batchSize, long leaseSeconds, String workerId) {
    public JobProperties {
        if (pollMillis <= 0) pollMillis = 1000;
        if (batchSize <= 0) batchSize = 10;
        if (leaseSeconds <= 0) leaseSeconds = 120;
    }
}
