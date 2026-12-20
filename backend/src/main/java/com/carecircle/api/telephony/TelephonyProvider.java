package com.carecircle.api.telephony;

import java.util.UUID;

/**
 * Places outbound calls. Implementations report call outcomes asynchronously through
 * {@code CallEngine.recordProviderEvent}, the same path a real provider's webhook uses.
 */
public interface TelephonyProvider {
    String name();

    /** @return the provider's call id. Throws {@link TelephonyUnavailableException} if the provider can't take the call. */
    String placeCall(UUID attemptId, String toE164) throws TelephonyUnavailableException;
}
