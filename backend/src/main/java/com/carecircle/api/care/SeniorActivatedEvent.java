package com.carecircle.api.care;

import java.util.UUID;

/** Published inside the transaction that moves a senior to ACTIVE. */
public record SeniorActivatedEvent(UUID seniorId, UUID byUserId) {}
