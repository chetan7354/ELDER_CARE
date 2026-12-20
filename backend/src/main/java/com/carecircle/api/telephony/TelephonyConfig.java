package com.carecircle.api.telephony;

import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class TelephonyConfig {
    @Bean
    TelephonyProvider telephonyProvider(@Value("${app.providers.telephony:simulator}") String provider, Environment env) {
        boolean prod = Arrays.asList(env.getActiveProfiles()).contains("prod");
        if (SimulatorTelephonyProvider.NAME.equals(provider)) {
            if (prod) throw new IllegalStateException("The phone simulator (mock telephony) must not run in production");
            return new SimulatorTelephonyProvider();
        }
        throw new IllegalStateException("Unknown or not-yet-built telephony provider: " + provider
                + ". Only 'simulator' exists so far; Exotel/Twilio adapters are planned (docs/IMPLEMENTATION_PLAN.md).");
    }
}
