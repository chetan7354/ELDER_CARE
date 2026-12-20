package com.carecircle.api.common;

import java.time.Instant;
import java.util.List;

public record ApiError(String code, String message, List<FieldError> fieldErrors, String requestId, Instant timestamp) {
    public record FieldError(String field, String message) {}
}
