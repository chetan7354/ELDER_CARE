package com.carecircle.api.sos;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Emergency booking policy.
 *
 * @param peoplePerRound     nearest people asked in each round (all may answer; first to accept goes)
 * @param hospitalsPerRound  nearest hospitals asked in each round, at the same time as the people
 * @param roundSeconds       wait before also asking the next nearest. Earlier requests stay open
 * @param searchMinutes      stop searching after this long and say plainly that nobody was found
 * @param hospitalRadiusKm   how far a hospital may be (people use app.dispatch.max-radius-km)
 * @param travelSpeedKmh     for the arrival estimate only
 */
@ConfigurationProperties(prefix = "app.sos")
public record SosProperties(int peoplePerRound, int hospitalsPerRound, int roundSeconds, int searchMinutes,
                            double hospitalRadiusKm, double travelSpeedKmh) {
    public SosProperties {
        if (peoplePerRound <= 0) peoplePerRound = 3;
        if (hospitalsPerRound <= 0) hospitalsPerRound = 1;
        if (roundSeconds <= 0) roundSeconds = 30;
        if (searchMinutes <= 0) searchMinutes = 10;
        if (hospitalRadiusKm <= 0) hospitalRadiusKm = 25;
        if (travelSpeedKmh <= 0) travelSpeedKmh = 20;
    }

    /** Straight-line distance with 30% added for roads. Always shown as an estimate. */
    int etaMinutes(int distanceMeters) {
        return Math.max(2, (int) Math.ceil(distanceMeters * 1.3 / 1000 / travelSpeedKmh * 60));
    }
}
