package com.carecircle.api.dispatch;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Dispatch policy. All of it is configuration, not code, so operations can tune it per city.
 *
 * @param maxRadiusKm           never offer a visit to anyone further than this, whatever their own radius
 * @param offerTimeoutSeconds   how long one wave of offers waits for an answer before moving on
 * @param criticalOfferTimeoutSeconds shorter wait for possible emergencies
 * @param waveSize              offers sent at once (1 = strictly nearest first)
 * @param criticalWaveSize      offers sent at once for possible emergencies (first to accept goes)
 * @param maxWaves              stop and hand to the care team after this many waves
 * @param locationMaxAgeHours   a responder location older than this is not trusted for matching
 * @param travelSpeedKmh        for the arrival estimate only (city average, labelled as an estimate)
 * @param arrivalGraceMinutes   alert the care team if the responder has not arrived by estimate + this
 */
@ConfigurationProperties(prefix = "app.dispatch")
public record DispatchProperties(double maxRadiusKm, int offerTimeoutSeconds, int criticalOfferTimeoutSeconds,
                                 int waveSize, int criticalWaveSize, int maxWaves, int locationMaxAgeHours,
                                 double travelSpeedKmh, int arrivalGraceMinutes) {
    public DispatchProperties {
        if (maxRadiusKm <= 0) maxRadiusKm = 10;
        if (offerTimeoutSeconds <= 0) offerTimeoutSeconds = 180;
        if (criticalOfferTimeoutSeconds <= 0) criticalOfferTimeoutSeconds = 90;
        if (waveSize <= 0) waveSize = 1;
        if (criticalWaveSize <= 0) criticalWaveSize = 2;
        if (maxWaves <= 0) maxWaves = 4;
        if (locationMaxAgeHours <= 0) locationMaxAgeHours = 12;
        if (travelSpeedKmh <= 0) travelSpeedKmh = 15;
        if (arrivalGraceMinutes <= 0) arrivalGraceMinutes = 15;
    }

    public int etaMinutes(int distanceMeters) {
        return Math.max(5, (int) Math.ceil(distanceMeters / 1000.0 / travelSpeedKmh * 60));
    }
}
