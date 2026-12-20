package com.carecircle.api.incidents;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.incidents")
public record IncidentProperties(int familyResponseMinutes) {
    public IncidentProperties {
        if (familyResponseMinutes <= 0) familyResponseMinutes = 20;
    }
}
