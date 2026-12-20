package com.carecircle.api.notifications;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.notifications")
public record NotificationProperties(String emailFrom, String webBaseUrl) {
    public NotificationProperties {
        if (webBaseUrl == null || webBaseUrl.isBlank()) webBaseUrl = "http://localhost:3000";
    }
}
