package com.carecircle.api.identity;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Bound from APP_SECURITY_* environment variables. The app refuses to start without a JWT secret. */
@Validated
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        @NotBlank @Size(min = 32, message = "JWT secret must be at least 32 characters") String jwtSecret,
        @NotBlank String jwtIssuer,
        @Min(1) long accessTokenMinutes,
        @Min(1) long refreshTokenDays,
        @Min(1) int maxFailedLogins,
        @Min(1) long lockoutMinutes,
        @Min(1) long invitationDays,
        /** Sign-ups allowed per IP address per hour (abuse guard). Raised only for automated test runs. */
        @Min(1) int registrationsPerIpPerHour,
        List<String> corsAllowedOrigins) {}
