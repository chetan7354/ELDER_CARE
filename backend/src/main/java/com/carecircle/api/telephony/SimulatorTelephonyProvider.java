package com.carecircle.api.telephony;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * MOCK. No real phone call is made. A placed call simply waits in the phone simulator screen, where a
 * tester decides what happens (answer, no answer, busy, switched off…). Used for free local testing.
 * Refused at startup in the "prod" profile.
 */
public class SimulatorTelephonyProvider implements TelephonyProvider {
    public static final String NAME = "simulator";
    private final AtomicBoolean outage = new AtomicBoolean(false);

    @Override
    public String name() { return NAME; }

    @Override
    public String placeCall(UUID attemptId, String toE164) throws TelephonyUnavailableException {
        if (outage.get()) throw new TelephonyUnavailableException("Simulated telephony outage");
        return "sim-" + UUID.randomUUID();
    }

    public void setOutage(boolean down) { outage.set(down); }
    public boolean isOutage() { return outage.get(); }
}
